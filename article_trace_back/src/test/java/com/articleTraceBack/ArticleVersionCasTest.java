package com.articleTraceBack;

import com.articleTraceBack.Utils.ArticleContentKeys;

import com.articleTraceBack.Service.ArticleService;
import com.articleTraceBack.Service.Support.ArticleWriteLock;
import com.articleTraceBack.exception.ArticleConcurrentEditException;
import com.articleTraceBack.exception.BusinessException;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.ArticleSnapshot;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import com.articleTraceBack.constant.ArticleState;

/**
 * 版本号并发判据：保存与审核都基于「进入接口时读到的版本」，任何后到的写入都会落空。
 *
 * <pre>mvn test -Dtest=ArticleVersionCasTest</pre>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
public class ArticleVersionCasTest {

    private static final int AUTHOR = 1;

    @Autowired
    private ArticleService articleService;

    @Autowired
    private ArticleMapper articleMapper;

    @Autowired
    private TestFixtures fixtures;

    @Autowired
    private ArticleWriteLock articleWriteLock;

    @MockitoBean
    private RustFsUtil rustFsUtil;

    /** 标题限 30 字符：取纳秒尾部 10 位足够唯一 */
    private String uniqueTitle() {
        String tag = String.valueOf(System.nanoTime());
        return "zz-test-ver-" + tag.substring(tag.length() - 10);
    }

    private int insertArticle(int userId, int categoryId, int state) {
        Article a = new Article();
        a.setTitle(uniqueTitle());
        a.setContentBase("zz-test-ver-content");
        if (Integer.valueOf(1).equals(state)) {
            a.setContentVersion(1);
        } else {
            a.setContentDraftVersion(1);
        }
        a.setState(state);
        a.setCategoryId(categoryId);
        a.setCreateUser(userId);
        a.setCreateTime(LocalDateTime.now());
        a.setCoverImg("");
        articleMapper.insert(a);
        return a.getId();
    }

    private ArticleSnapshot snapshotOf(int id) {
        Article raw = articleMapper.selectById(id);
        return new ArticleSnapshot(raw.getState(), ArticleContentKeys.key(raw), raw.getCoverImg(), raw.getVersion());
    }

    /** 模拟作者保存：自己读一份最新快照 */
    private void save(int id, int userId, int state, String body) {
        Article edit = new Article();
        edit.setId(id);
        edit.setCreateUser(userId);
        edit.setTitle(uniqueTitle());
        edit.setContent(body);
        edit.setState(state);
        articleService.articleAddOrUpdate(edit, 1, null, "zz-test-ver", snapshotOf(id));
    }

    private Article editWithStaleSnapshot(int id, int userId, int state, String body) {
        Article edit = new Article();
        edit.setId(id);
        edit.setCreateUser(userId);
        edit.setTitle(uniqueTitle());
        edit.setContent(body);
        edit.setState(state);
        return edit;
    }

    /** C-1：作者在待审期间改了正文，站长用审阅时那一版点通过必须落空 */
    @Test
    public void approveFailsWhenAuthorEditedPendingArticle() {
        int userId = fixtures.ensureUser(AUTHOR);
        int categoryId = fixtures.ensureCategory(userId);
        int id = insertArticle(userId, categoryId, ArticleState.PENDING);
        given(rustFsUtil.upload(any(), anyString(), anyString())).willReturn(true);
        given(rustFsUtil.delete(anyString(), anyString())).willReturn(true);

        ArticleSnapshot reviewer = snapshotOf(id);
        save(id, userId, ArticleState.PENDING, "作者改后的正文");

        assertThrows(BusinessException.class,
                () -> articleService.updateState(id, ArticleState.PUBLISHED, null, reviewer),
                "正文已换、版本已变，审核必须落空");
        Article after = articleMapper.selectById(id);
        assertEquals(ArticleState.PENDING, after.getState(), "落空的审核不能改变状态");
        assertTrue(after.getVersion() > reviewer.version(), "每次写入都应推高版本");
    }

    /** C-3：B 先完成、A 后到达——A 的旧快照必须落空，而不是覆盖 B */
    @Test
    public void saveFailsWhenAnotherWriterCompletedFirst() {
        int userId = fixtures.ensureUser(AUTHOR);
        int categoryId = fixtures.ensureCategory(userId);
        int id = insertArticle(userId, categoryId, ArticleState.DRAFT);
        given(rustFsUtil.upload(any(), anyString(), anyString())).willReturn(true);

        ArticleSnapshot aSnapshot = snapshotOf(id);          // A 进入接口时的读数
        save(id, userId, ArticleState.DRAFT, "B 的正文");
        Article afterB = articleMapper.selectById(id);
        clearInvocations(rustFsUtil);

        Article aEdit = editWithStaleSnapshot(id, userId, ArticleState.DRAFT, "A 的正文");
        aEdit.setVersion(999L);                              // 请求体里的版本不得参与写入
        assertThrows(ArticleConcurrentEditException.class,
                () -> articleService.articleAddOrUpdate(aEdit, 1, null, "zz-test-ver", aSnapshot),
                "基于旧快照的保存必须落空");

        verify(rustFsUtil, never()).upload(any(), anyString(), anyString());
        Article afterA = articleMapper.selectById(id);
        assertEquals(ArticleContentKeys.key(afterB), ArticleContentKeys.key(afterA), "A 不能覆盖 B 的正文");
        assertEquals(afterB.getVersion(), afterA.getVersion(), "落空的写入不推高版本");
        String token = articleWriteLock.tryAcquire(id);
        assertNotNull(token, "旧快照拒绝后必须释放写锁");
        articleWriteLock.release(id, token);
    }

    /** 写锁被占用时，审核不能进入，状态保持不变 */
    @Test
    public void reviewRejectsWhileWriteLockHeld() {
        int userId = fixtures.ensureUser(AUTHOR);
        int categoryId = fixtures.ensureCategory(userId);
        int id = insertArticle(userId, categoryId, ArticleState.PENDING);
        ArticleSnapshot snapshot = snapshotOf(id);
        String token = articleWriteLock.tryAcquire(id);
        assertNotNull(token);
        try {
            assertThrows(ArticleConcurrentEditException.class,
                    () -> articleService.updateState(id, ArticleState.PUBLISHED, null, snapshot),
                    "写锁被占用时审核必须拒绝进入");
            assertEquals(ArticleState.PENDING, articleMapper.selectById(id).getState());
        } finally {
            articleWriteLock.release(id, token);
        }
    }

    /** ABA：2→3→2 之后，用最初那一版审核仍然必须落空 */
    @Test
    public void oldVersionCannotBeReusedAfterStateReturns() {
        int userId = fixtures.ensureUser(AUTHOR);
        int categoryId = fixtures.ensureCategory(userId);
        int id = insertArticle(userId, categoryId, ArticleState.PENDING);
        given(rustFsUtil.upload(any(), anyString(), anyString())).willReturn(true);
        given(rustFsUtil.delete(anyString(), anyString())).willReturn(true);

        ArticleSnapshot initial = snapshotOf(id);
        articleService.updateState(id, ArticleState.REJECTED, "先驳回", initial);
        save(id, userId, ArticleState.PENDING, "改完重投");
        assertEquals(ArticleState.PENDING, articleMapper.selectById(id).getState());

        assertThrows(BusinessException.class,
                () -> articleService.updateState(id, ArticleState.PUBLISHED, null, initial),
                "状态虽然回到了待审，但版本已经变了，旧审核结果不能复用");
        assertEquals(ArticleState.PENDING, articleMapper.selectById(id).getState());
    }

    /** 新增从版本 0 开始，客户端传什么版本都不生效 */
    @Test
    public void insertStartsAtZeroAndIgnoresClientVersion() {
        int userId = fixtures.ensureUser(AUTHOR);
        int categoryId = fixtures.ensureCategory(userId);
        given(rustFsUtil.upload(any(), anyString(), anyString())).willReturn(true);

        Article article = new Article();
        article.setTitle(uniqueTitle());
        article.setContent("新增正文");
        article.setState(ArticleState.DRAFT);
        article.setCategoryId(categoryId);
        article.setCreateUser(userId);
        article.setCreateTime(LocalDateTime.now());
        article.setVersion(999L);

        articleService.articleAddOrUpdate(article, 0, null, "zz-test-ver", null);
        assertEquals(0L, articleMapper.selectById(article.getId()).getVersion(), "新增必须从 0 开始");
    }
}
