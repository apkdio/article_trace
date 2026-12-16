package com.articleTraceBack;

import com.articleTraceBack.Service.Support.ObjectReconcileService;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.mapper.AvatarApplyMapper;
import com.articleTraceBack.mapper.CommentMapper;
import com.articleTraceBack.mapper.UserMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.AvatarApply;
import com.articleTraceBack.pojo.Comment;
import com.articleTraceBack.pojo.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import com.articleTraceBack.constant.ArticleState;
import com.articleTraceBack.constant.ApplyStatus;

/**
 * 对账服务的判定与安全阀：白名单命中不删、太新的不删、形态不明的只报告；
 * dry-run 一律不删；孤儿占比超阈值时整轮不删；单轮删除受上限约束。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "notification.mail.enabled=false")
public class ObjectReconcileServiceTest {

    @Autowired
    private ObjectReconcileService reconcileService;
    @Autowired
    private ArticleMapper articleMapper;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private CommentMapper commentMapper;
    @Autowired
    private AvatarApplyMapper avatarApplyMapper;
    @Autowired
    private TestFixtures fixtures;

    @MockitoBean
    private RustFsUtil rustFsUtil;

    private String base;
    private String coverKey;
    private String userPicKey;
    private String pendingKey;

    @BeforeEach
    public void setUp() {
        int author = fixtures.ensureUser(1);
        int applicant = fixtures.ensureUser(2);
        int category = fixtures.ensureCategory(author);

        base = "zz-rc-" + System.nanoTime();
        coverKey = "zz-rc-cover-" + System.nanoTime() + ".png";
        userPicKey = "zz-rc-avatar-" + System.nanoTime() + ".jpg";
        pendingKey = "zz-rc-pending-" + System.nanoTime() + ".jpg";

        Article article = new Article();
        article.setTitle("zz-rc-文章-" + System.nanoTime());
        article.setContentBase(base);
        article.setContentVersion(2);
        article.setContentDraftVersion(3);
        article.setCoverImg(coverKey);
        article.setState(ArticleState.PUBLISHED);
        article.setCreateUser(author);
        article.setCategoryId(category);
        article.setCreateTime(LocalDateTime.now());
        articleMapper.insert(article);

        User user = new User();
        user.setId(applicant);
        user.setUserPic(userPicKey);
        userMapper.updateById(user);

        Comment comment = new Comment();
        comment.setArticleId(article.getId());
        comment.setUserId(author);
        comment.setContent("zz-rc");
        comment.setUserPic(userPicKey);
        comment.setCreateTime(LocalDateTime.now());
        commentMapper.insert(comment);

        AvatarApply apply = new AvatarApply();
        apply.setUserId(applicant);
        apply.setPendingPic(pendingKey);
        apply.setStatus(ApplyStatus.PENDING);
        apply.setCreateTime(LocalDateTime.now());
        avatarApplyMapper.insert(apply);
    }

    @Test
    public void dryRunOnlyReports() {
        setConfig(true, 24, 500, 0.9);
        stubBuckets();
        reconcileService.reconcileAll();
        verify(rustFsUtil, never()).delete(anyString(), anyString());
    }

    @Test
    public void deletesOnlyOldOrphans() {
        setConfig(false, 24, 500, 0.9);
        stubBuckets();
        reconcileService.reconcileAll();

        // 超过 24h 的孤儿被删（含迁移前的老对象名）
        verify(rustFsUtil).delete(eq(base + "_v9.json"), eq("json"));
        verify(rustFsUtil).delete(eq("1700000000000-1-abcdef12.json"), eq("json"));
        verify(rustFsUtil).delete(eq("zz-rc-old-" + suffixOf(base) + ".png"), eq("image"));
        verify(rustFsUtil).delete(eq("zz-rc-avatarbad-" + suffixOf(base) + ".jpg"), eq("avatar"));
        // 太新、被引用、形态不明的一律不删
        verify(rustFsUtil, never()).delete(eq(base + "_v8.json"), anyString());
        verify(rustFsUtil, never()).delete(eq(base + "_v2.json"), anyString());
        verify(rustFsUtil, never()).delete(eq(coverKey), anyString());
        verify(rustFsUtil, never()).delete(eq(pendingKey), anyString());
        verify(rustFsUtil, never()).delete(eq("weird.json"), anyString());
    }

    @Test
    public void abortsWhenOrphanRatioTooHigh() {
        setConfig(false, 24, 500, 0.1);
        stubBuckets();
        reconcileService.reconcileAll();
        verify(rustFsUtil, never()).delete(anyString(), anyString());
    }

    @Test
    public void respectsDeleteLimit() {
        setConfig(false, 24, 0, 0.9);
        stubBuckets();
        reconcileService.reconcileAll();
        verify(rustFsUtil, never()).delete(anyString(), anyString());
    }

    private void setConfig(boolean dryRun, int graceHours, int deleteLimit, double abortRatio) {
        ReflectionTestUtils.setField(reconcileService, "dryRun", dryRun);
        ReflectionTestUtils.setField(reconcileService, "graceHours", graceHours);
        ReflectionTestUtils.setField(reconcileService, "deleteLimit", deleteLimit);
        ReflectionTestUtils.setField(reconcileService, "abortRatio", abortRatio);
        given(rustFsUtil.delete(anyString(), anyString())).willReturn(true);
    }

    /** 对象名里带 base 的唯后缀，避免与其它用例数据串味 */
    private String suffixOf(String key) {
        return key.substring("zz-rc-".length());
    }

    private void stubBuckets() {
        String suffix = suffixOf(base);
        Instant old = Instant.now().minus(2, ChronoUnit.DAYS);
        Instant fresh = Instant.now().minus(1, ChronoUnit.HOURS);
        doAnswer(inv -> {
            String type = inv.getArgument(0);
            Consumer<RustFsUtil.StoredObject> consumer = inv.getArgument(1);
            if ("json".equals(type)) {
                consumer.accept(new RustFsUtil.StoredObject(base + "_v2.json", old, 10));
                consumer.accept(new RustFsUtil.StoredObject(base + "_v9.json", old, 10));
                consumer.accept(new RustFsUtil.StoredObject(base + "_v8.json", fresh, 10));
                consumer.accept(new RustFsUtil.StoredObject("1700000000000-1-abcdef12.json", old, 10));
                consumer.accept(new RustFsUtil.StoredObject("weird.json", old, 10));
            } else if ("image".equals(type)) {
                consumer.accept(new RustFsUtil.StoredObject(coverKey, old, 10));
                consumer.accept(new RustFsUtil.StoredObject("zz-rc-old-" + suffix + ".png", old, 10));
                consumer.accept(new RustFsUtil.StoredObject("zz-rc-new-" + suffix + ".png", fresh, 10));
            } else {
                consumer.accept(new RustFsUtil.StoredObject(pendingKey, old, 10));
                consumer.accept(new RustFsUtil.StoredObject("zz-rc-avatarbad-" + suffix + ".jpg", old, 10));
            }
            return null;
        }).when(rustFsUtil).listObjects(anyString(), any());
    }
}
