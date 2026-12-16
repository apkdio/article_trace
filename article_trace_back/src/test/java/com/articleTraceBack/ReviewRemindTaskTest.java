package com.articleTraceBack;

import com.articleTraceBack.Utils.CurrentUser;

import com.articleTraceBack.Service.AuthorApplyService;
import com.articleTraceBack.Service.AvatarApplyService;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.mapper.AuthorApplyMapper;
import com.articleTraceBack.mapper.AvatarApplyMapper;
import com.articleTraceBack.mapper.NotificationMapper;
import com.articleTraceBack.mapper.ProfileApplyMapper;
import com.articleTraceBack.mapper.ReportMapper;
import com.articleTraceBack.mapper.UserMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.AuthorApply;
import com.articleTraceBack.pojo.AvatarApply;
import com.articleTraceBack.pojo.Notification;
import com.articleTraceBack.pojo.ProfileApply;
import com.articleTraceBack.pojo.Report;
import com.articleTraceBack.pojo.User;
import com.articleTraceBack.scheduledTask.ReviewRemindTask;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.articleTraceBack.constant.ArticleState;
import com.articleTraceBack.constant.ApplyStatus;

/**
 * 待审提醒任务：审核中心五类待办（文章 / 头像 / 作者申请 / 资料 / 举报）各自有待审时提醒站长，
 * 无待审时不打扰。计数与 /review/summary 共用 {@code ReviewSummary}。
 *
 * <p>场景临时改为 inbox、关闭邮件渠道，便于直接断言站内信。</p>
 *
 * <pre>mvn test -Dtest=ReviewRemindTaskTest</pre>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "notification.mail.enabled=false",
        "notification.scenes.article-remind=inbox",
        "notification.scenes.avatar-remind=inbox",
        "notification.scenes.author-apply-remind=inbox",
        "notification.scenes.profile-remind=inbox",
        "notification.scenes.report-remind=inbox"
})
public class ReviewRemindTaskTest {

    private static final String TITLE_ARTICLE = "有文章待审核";
    private static final String TITLE_AVATAR = "有头像待审核";
    private static final String TITLE_AUTHOR = "有作者申请待审批";
    private static final String TITLE_PROFILE = "有资料修改待审核";
    private static final String TITLE_REPORT = "有举报待处理";

    @Autowired
    private ReviewRemindTask remindTask;

    @Autowired
    private AuthorApplyService authorApplyService;

    @Autowired
    private AvatarApplyService avatarApplyService;

    @Autowired
    private ArticleMapper articleMapper;

    @Autowired
    private AuthorApplyMapper authorApplyMapper;

    @Autowired
    private AvatarApplyMapper avatarApplyMapper;

    @Autowired
    private ProfileApplyMapper profileApplyMapper;

    @Autowired
    private ReportMapper reportMapper;

    @Autowired
    private NotificationMapper notificationMapper;

    @Autowired
    private UserMapper userMapper;

    private Integer articleId;
    private Integer authorApplyId;
    private Integer avatarApplyId;
    private Integer profileApplyId;
    private Integer reportId;

    @AfterEach
    public void tearDown() {
        if (articleId != null) {
            articleMapper.deleteById(articleId);
            articleId = null;
        }
        if (authorApplyId != null) {
            authorApplyMapper.deleteById(authorApplyId);
            authorApplyId = null;
        }
        if (avatarApplyId != null) {
            avatarApplyMapper.deleteById(avatarApplyId);
            avatarApplyId = null;
        }
        if (profileApplyId != null) {
            profileApplyMapper.deleteById(profileApplyId);
            profileApplyId = null;
        }
        if (reportId != null) {
            reportMapper.deleteById(reportId);
            reportId = null;
        }
        notificationMapper.delete(new QueryWrapper<Notification>().in("title",
                TITLE_ARTICLE, TITLE_AVATAR, TITLE_AUTHOR, TITLE_PROFILE, TITLE_REPORT));
    }

    private User master() {
        return userMapper.selectList(new QueryWrapper<User>().eq("type", CurrentUser.ROLE_MASTER)).getFirst();
    }

    private long remindCount(int receiverId, String title) {
        QueryWrapper<Notification> nw = new QueryWrapper<>();
        nw.eq("receiver_id", receiverId).eq("title", title);
        return notificationMapper.selectCount(nw);
    }

    @Test
    public void remindsArticleWhenPendingExists() {
        User master = master();
        Article a = new Article();
        a.setTitle("zz-remind-" + System.nanoTime() % 100000);
        a.setContentBase("zz-remind-test");
        a.setContentDraftVersion(1);
        a.setState(ArticleState.PENDING);
        a.setCreateUser(master.getId());
        a.setCreateTime(LocalDateTime.now());
        a.setCoverImg("");
        articleMapper.insert(a);
        articleId = a.getId();

        remindTask.remindPendingReviews();

        assertTrue(remindCount(master.getId(), TITLE_ARTICLE) >= 1, "站长应收到文章待审提醒");
        assertEquals(2, articleMapper.selectById(articleId).getState(), "提醒不应改变文章状态");
    }

    @Test
    public void remindsAvatarWhenPendingExists() {
        User master = master();
        AvatarApply apply = new AvatarApply();
        apply.setUserId(master.getId());
        apply.setPendingPic("zz-test-remind.png");
        apply.setStatus(ApplyStatus.PENDING);
        apply.setCreateTime(LocalDateTime.now());
        avatarApplyMapper.insert(apply);
        avatarApplyId = apply.getId();

        remindTask.remindPendingReviews();

        assertTrue(avatarApplyService.pendingCount() >= 1, "应存在待审头像");
        assertTrue(remindCount(master.getId(), TITLE_AVATAR) >= 1, "站长应收到头像待审提醒");
    }

    @Test
    public void remindsAuthorApplyWhenPendingExists() {
        User master = master();
        AuthorApply apply = new AuthorApply();
        apply.setUserId(master.getId());
        apply.setReason("测试待审提醒");
        apply.setStatus(ApplyStatus.PENDING);
        apply.setCreateTime(LocalDateTime.now());
        authorApplyMapper.insert(apply);
        authorApplyId = apply.getId();

        remindTask.remindPendingReviews();

        assertTrue(authorApplyService.pendingCount() >= 1, "应存在待审作者申请");
        assertTrue(remindCount(master.getId(), TITLE_AUTHOR) >= 1, "站长应收到作者申请待审提醒");
    }

    @Test
    public void remindsProfileWhenPendingExists() {
        User master = master();
        ProfileApply apply = new ProfileApply();
        apply.setUserId(master.getId());
        apply.setType(ProfileApply.TYPE_NICKNAME);
        apply.setPendingValue("zz-待审昵称");
        apply.setBaseValue("home测试");
        apply.setStatus(ApplyStatus.PENDING);
        apply.setCreateTime(LocalDateTime.now());
        profileApplyMapper.insert(apply);
        profileApplyId = apply.getId();

        remindTask.remindPendingReviews();

        assertTrue(remindCount(master.getId(), TITLE_PROFILE) >= 1, "站长应收到资料待审提醒");
    }

    @Test
    public void remindsReportWhenPendingExists() {
        User master = master();
        Report report = new Report();
        report.setReporterId(master.getId());
        report.setTargetType("article");
        report.setTargetId(105);
        report.setReason("测试待审提醒");
        report.setStatus(ApplyStatus.PENDING);
        report.setCreateTime(LocalDateTime.now());
        reportMapper.insert(report);
        reportId = report.getId();

        remindTask.remindPendingReviews();

        assertTrue(remindCount(master.getId(), TITLE_REPORT) >= 1, "站长应收到举报待处理提醒");
    }

    @Test
    public void noRemindWhenNothingPending() {
        // 清空五类待办后应一条提醒都不产生
        articleMapper.delete(new QueryWrapper<Article>().eq("state", 2));
        authorApplyMapper.delete(new QueryWrapper<AuthorApply>().eq("status", ApplyStatus.PENDING));
        avatarApplyMapper.delete(new QueryWrapper<AvatarApply>().eq("status", ApplyStatus.PENDING));
        profileApplyMapper.delete(new QueryWrapper<ProfileApply>().eq("status", ApplyStatus.PENDING));
        reportMapper.delete(new QueryWrapper<Report>().eq("status", ApplyStatus.PENDING));

        remindTask.remindPendingReviews();

        List<String> titles = List.of(TITLE_ARTICLE, TITLE_AVATAR, TITLE_AUTHOR, TITLE_PROFILE, TITLE_REPORT);
        for (String title : titles) {
            QueryWrapper<Notification> nw = new QueryWrapper<>();
            nw.eq("title", title);
            assertEquals(0L, notificationMapper.selectCount(nw).longValue(), "无待办时不应产生提醒：" + title);
        }
    }
}
