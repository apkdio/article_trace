package com.articleTraceBack;

import com.articleTraceBack.Service.ArticleService;
import com.articleTraceBack.Utils.ArticleContentKeys;
import com.articleTraceBack.exception.ArticleConcurrentEditException;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.constant.RedisKeys;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.ArticleSnapshot;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 两处缺陷的回归测试。
 *
 * <p><b>① 文章编辑不得丢正文</b>：原实现在写库之前就删掉了旧正文文件。
 * 一旦写库那一步失败（DB 抖动、超时，或并发下撞唯一索引），DB 会指向一个已被删除的对象，
 * 该文章的正文就静默变空——不报错，只有用户自己再编辑一次才会恢复。
 * 现在改为先写库、成功后才删旧文件，写库失败则回收刚上传的新文件。</p>
 *
 * <p>注意此处直接调用 Service：Controller 在串行的重名场景下会提前 return，
 * 根本走不到这里，所以只有并发（或绕过 Controller）才可能触发索引冲突。
 * 本用例正是要覆盖那条路径。</p>
 *
 * <p><b>② 热门文章缓存损坏不得让接口 500</b>：原实现把缓存当逗号拼接字符串解析，
 * 空串与含逗号的标题都会导致异常；现在用 JSON 存储并对损坏内容回退查库。</p>
 *
 * <p>对象存储用 Mock：本用例要验证的是「删旧文件与写库的先后顺序」，
 * Mock 能直接断言"撞名时压根没调用过 delete"，比连真实存储更确定。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
public class ArticleEditAndCacheSafetyTest {

    private static final int AUTHOR = 1;

    @Autowired
    private ArticleService articleService;

    @Autowired
    private ArticleMapper articleMapper;

    @Autowired
    private TestFixtures fixtures;

    @Autowired
    @Qualifier("stringRedisTemplateArticle")
    private StringRedisTemplate redis;

    @MockitoBean
    private RustFsUtil rustFsUtil;

    /** 入口快照：模拟 controller 在请求进入时读到的版本 */
    private ArticleSnapshot snapshotOf(int id) {
        Article raw = articleMapper.selectById(id);
        return new ArticleSnapshot(raw.getState(), ArticleContentKeys.key(raw), raw.getCoverImg(), raw.getVersion());
    }

    /** 造一篇直接指定正文对象名前缀的文章（绕过上传，便于断言） */
    private int insertArticle(int userId, String title, String contentBase) {
        Article a = new Article();
        a.setTitle(title);
        a.setContentBase(contentBase);
        a.setContentDraftVersion(1);
        a.setState(ArticleService.STATE_DRAFT);
        a.setCreateUser(userId);
        a.setCreateTime(LocalDateTime.now());
        a.setCoverImg("");
        articleMapper.insert(a);
        return a.getId();
    }

    /**
     * 写库因唯一索引冲突失败时，旧正文必须完好。
     *
     * <p>Controller 在串行重名时会提前拦截，所以这条路径只在并发下出现——
     * 这里直接调 Service 来复现它。</p>
     */
    @Test
    public void editKeepsOldContentWhenTitleConflicts() {
        int userId = fixtures.ensureUser(AUTHOR);
        String oldBase = "zz-test-old-" + System.nanoTime();
        int id = insertArticle(userId, "zz-test-标题A-" + System.nanoTime(), oldBase);
        insertArticle(userId, "zz-test-标题B-" + System.nanoTime(), "zz-test-other");
        // 取库里那篇「标题B」的标题，制造唯一索引冲突
        String conflictTitle = articleMapper.selectObjs(
                        new QueryWrapper<Article>().select("title")
                                .eq("create_user", userId).ne("id", id).last("limit 1"))
                .stream().findFirst().map(Object::toString).orElseThrow();

        given(rustFsUtil.upload(any(), anyString(), anyString())).willReturn(true);
        given(rustFsUtil.delete(anyString(), anyString())).willReturn(true);

        Article edit = new Article();
        edit.setId(id);
        edit.setCreateUser(userId);
        edit.setTitle(conflictTitle);
        edit.setContent("被编辑后的正文内容");
        edit.setState(ArticleService.STATE_DRAFT);

        assertThrows(Exception.class, () -> articleService.articleAddOrUpdate(edit, 1, null, "zz-test-edit", snapshotOf(id)),
                "标题撞唯一索引应当抛异常（由上层转友好提示）");

        // 核心断言：没有任何正文对象被删（覆盖草稿槽时对象与库里正在用的一致，删了就丢正文）
        verify(rustFsUtil, never()).delete(ArgumentMatchers.argThat(k -> k != null && k.endsWith(".json")), eq("json"));
        // DB 仍指向原前缀
        assertEquals(oldBase, articleMapper.selectById(id).getContentBase(),
                "写库失败时 DB 必须仍指向旧的正文对象");
    }

    @Test
    public void draftSaveOverwritesSameSlotWithoutDeletingContent() {
        int userId = fixtures.ensureUser(AUTHOR);
        String base = "zz-test-old2-" + System.nanoTime();
        int id = insertArticle(userId, "zz-test-正常编辑-" + System.nanoTime(), base);
        String before = ArticleContentKeys.key(articleMapper.selectById(id));

        given(rustFsUtil.upload(any(), anyString(), anyString())).willReturn(true);
        given(rustFsUtil.delete(anyString(), anyString())).willReturn(true);

        Article edit = new Article();
        edit.setId(id);
        edit.setCreateUser(userId);
        edit.setTitle("zz-test-改后标题-" + System.nanoTime());
        edit.setContent("新正文");
        edit.setState(ArticleService.STATE_DRAFT);

        articleService.articleAddOrUpdate(edit, 1, null, "zz-test-edit", snapshotOf(id));

        // 草稿不占版本：仍写同一个槽，且不删正在用的对象
        Article after = articleMapper.selectById(id);
        assertEquals(before, ArticleContentKeys.key(after), "草稿保存应覆盖同一个版本槽");
        verify(rustFsUtil, never()).delete(ArgumentMatchers.argThat(k -> k != null && k.endsWith(".json")), eq("json"));
    }

    /** 草稿只有一份：连存两次写同一个槽、不动 content_version；改成发布才把指针交给它 */
    @Test
    public void draftSaveReusesSameSlotUntilPublished() {
        int userId = fixtures.ensureUser(AUTHOR);
        String base = "zz-test-draft-" + System.nanoTime();
        int id = insertArticle(userId, "zz-test-草稿槽-" + System.nanoTime(), base);
        given(rustFsUtil.upload(any(), anyString(), anyString())).willReturn(true);
        given(rustFsUtil.delete(anyString(), anyString())).willReturn(true);

        Article edit = new Article();
        edit.setId(id);
        edit.setCreateUser(userId);
        edit.setTitle("zz-test-草稿槽改-" + System.nanoTime());
        edit.setContent("第一稿");
        edit.setState(ArticleService.STATE_DRAFT);
        articleService.articleAddOrUpdate(edit, 1, null, "zz-test-edit", snapshotOf(id));

        Article afterDraft = articleMapper.selectById(id);
        assertEquals(1, afterDraft.getContentDraftVersion(), "草稿槽仍在 v1");
        assertEquals(0, afterDraft.getContentVersion(), "草稿不推进发布版本");

        // 再存一次草稿：同一个槽、同一个对象
        edit.setContent("第二稿");
        articleService.articleAddOrUpdate(edit, 1, null, "zz-test-edit", snapshotOf(id));
        verify(rustFsUtil, org.mockito.Mockito.times(2))
                .upload(any(), anyString(), eq(base + "_v1.json"));
        assertEquals(1, articleMapper.selectById(id).getContentDraftVersion());

        // 改成发布：指针指向草稿槽，草稿清空
        edit.setState(ArticleService.STATE_PUBLISHED);
        articleService.articleAddOrUpdate(edit, 1, null, "zz-test-edit", snapshotOf(id));
        Article afterPublish = articleMapper.selectById(id);
        assertEquals(1, afterPublish.getContentVersion());
        assertNull(afterPublish.getContentDraftVersion());
    }

    @Test
    public void hotArticlesSurvivesDamagedCache() {
        String cacheKey = RedisKeys.ARTICLE_HOT_TOP10;

        // 空串：旧实现写空库时留下 ""，之后 parseInt("") 直接抛异常
        redis.opsForValue().set(cacheKey, "");
        assertDoesNotThrow(() -> articleService.getViewsTop10(),
                "缓存为空串时应回退查库，而不是抛异常");

        // 完全损坏的内容同样不应让接口崩
        redis.opsForValue().set(cacheKey, "这不是JSON{{");
        assertDoesNotThrow(() -> articleService.getViewsTop10(),
                "缓存内容损坏时应回退查库，而不是抛异常");

        // 正常 JSON 空数组：命中缓存返回空列表
        redis.opsForValue().set(cacheKey, "[]");
        List<Article> hot = articleService.getViewsTop10();
        assertNotNull(hot);
        assertEquals(0, hot.size(), "缓存为空列表时应返回空列表");

        redis.delete(cacheKey);
    }

    @Test
    public void hotArticlesHandlesTitleWithComma() {
        // 标题允许含逗号（Article.title 的正则不排除逗号），
        // 旧的逗号拼接格式会因此错位；JSON 不受影响
        String cacheKey = RedisKeys.ARTICLE_HOT_TOP10;
        redis.opsForValue().set(cacheKey,
                "[{\"id\":1,\"title\":\"标题,含逗号\",\"views\":42}]");

        List<Article> hot = assertDoesNotThrow(() -> articleService.getViewsTop10());
        assertNotNull(hot);
        assertEquals(1, hot.size());
        assertEquals("标题,含逗号", hot.get(0).getTitle());

        redis.delete(cacheKey);
    }

    /**
     * P1-3 / version：保存与审核并发时，后到的一方要落空，
     * 不允许出现「驳回成功、保存又把状态写回已发布」这种状态机外的转移。
     */
    @Test
    public void editFailsWhenStateChangedSinceRead() {
        int userId = fixtures.ensureUser(AUTHOR);
        int id = insertArticle(userId, "zz-test-状态竞争-" + System.nanoTime(), "zz-test-old3.json");
        // 进入请求时读到的快照（草稿、版本 0）
        ArticleSnapshot stale = snapshotOf(id);
        // 模拟「读取后、保存前」审核把它改成了待审(2)：审核同样会自增版本
        articleMapper.update(null, new UpdateWrapper<Article>()
                .eq("id", id).set("state", ArticleService.STATE_PENDING)
                .setSql("version = version + 1"));

        given(rustFsUtil.upload(any(), anyString(), anyString())).willReturn(true);
        given(rustFsUtil.delete(anyString(), anyString())).willReturn(true);

        Article edit = new Article();
        edit.setId(id);
        edit.setCreateUser(userId);
        edit.setTitle("zz-test-状态竞争改-" + System.nanoTime());
        edit.setContent("新正文");
        edit.setState(ArticleService.STATE_PUBLISHED);

        // 快照里的版本还是读取时的 0：库里已被审核推成 1，版本 CAS 应落空并抛「刚被改过」
        assertThrows(ArticleConcurrentEditException.class,
                () -> articleService.articleAddOrUpdate(edit, 1, null, "zz-test-edit", stale),
                "状态在读取后被审核改过，保存必须落空而不是覆盖");
        // 状态不被保存动作改写，仍是审核落下的 2
        assertEquals(ArticleService.STATE_PENDING, articleMapper.selectById(id).getState(),
                "并发下状态必须停留在审核结果上");
    }

    /** P1-10：保存成功后，本次写入的正文缓存键要清掉，不能等 TTL 自然过期 */
    @Test
    public void editEvictsOldContentCacheKey() {
        int userId = fixtures.ensureUser(AUTHOR);
        String base = "zz-test-old4-" + System.nanoTime();
        int id = insertArticle(userId, "zz-test-缓存键清理-" + System.nanoTime(), base);

        given(rustFsUtil.upload(any(), anyString(), anyString())).willReturn(true);
        given(rustFsUtil.delete(anyString(), anyString())).willReturn(true);

        Article edit = new Article();
        edit.setId(id);
        edit.setCreateUser(userId);
        edit.setTitle("zz-test-缓存键清理改-" + System.nanoTime());
        edit.setContent("新正文");
        edit.setState(ArticleService.STATE_DRAFT);

        articleService.articleAddOrUpdate(edit, 1, null, "zz-test-edit", snapshotOf(id));
        // 草稿槽原地覆盖，缓存里还是上一份正文
        verify(rustFsUtil).evictContentCache(base + "_v1.json");
    }

    /** 编辑提交整行数据：views / create_time 不得被请求体里的旧值回写 */
    @Test
    public void saveDoesNotOverwriteViewsOrCreateTime() {
        int userId = fixtures.ensureUser(AUTHOR);
        int id = insertArticle(userId, "zz-test-写回-" + System.nanoTime(), "zz-test-old5");
        articleMapper.update(null, new UpdateWrapper<Article>().eq("id", id).setSql("views = views + 7"));
        Article before = articleMapper.selectById(id);

        given(rustFsUtil.upload(any(), anyString(), anyString())).willReturn(true);
        given(rustFsUtil.delete(anyString(), anyString())).willReturn(true);

        Article edit = new Article();
        edit.setId(id);
        edit.setCreateUser(userId);
        edit.setTitle("zz-test-写回改-" + System.nanoTime());
        edit.setContent("新正文");
        edit.setState(ArticleService.STATE_DRAFT);
        // 编辑抽屉回传的是打开页面时那一行：期间累加的浏览量、原始创建时间都在里面
        edit.setViews(0L);
        edit.setCreateTime(before.getCreateTime().minusDays(3));

        articleService.articleAddOrUpdate(edit, 1, null, "zz-test-edit", snapshotOf(id));

        Article after = articleMapper.selectById(id);
        assertEquals(7L, after.getViews(), "保存不得覆盖期间累加的浏览量");
        assertEquals(before.getCreateTime(), after.getCreateTime(), "创建时间不得被回写");
    }

    /** P1-10：删除文章先删库行再删对象；对象删失败也不复活库行 */
    @Test
    public void deleteRemovesDbRowBeforeObjects() {        int userId = fixtures.ensureUser(AUTHOR);
        String oldKey = "zz-test-del-" + System.nanoTime() + ".json";
        int id = insertArticle(userId, "zz-test-删除顺序-" + System.nanoTime(), oldKey);

        given(rustFsUtil.delete(anyString(), anyString())).willReturn(false);

        articleService.deleteArticle(id);
        assertNull(articleMapper.selectById(id), "库行必须已删除");
    }

    /** DATA-2：删除按库中最新对象名清理，调用方早先读到的旧快照不再参与 */
    @Test
    public void deleteRemovesLatestStoredObjects() {
        int userId = fixtures.ensureUser(AUTHOR);
        String oldCover = "zz-test-old-cover-" + System.nanoTime() + ".png";
        String newCover = "zz-test-new-cover-" + System.nanoTime() + ".png";
        String oldBase = "zz-test-del-old-base-" + System.nanoTime();
        String newBase = "zz-test-del-new-base-" + System.nanoTime();
        int id = insertArticle(userId, "zz-test-删除最新对象-" + System.nanoTime(), oldBase);
        UpdateWrapper<Article> init = new UpdateWrapper<>();
        init.eq("id", id).set("cover_img", oldCover);
        articleMapper.update(null, init);

        // 模拟「调用方读到旧快照后、真正删除前」有人保存了新版：封面/正文对象名与版本变化
        UpdateWrapper<Article> update = new UpdateWrapper<>();
        update.eq("id", id)
                .set("cover_img", newCover)
                .set("content_base", newBase)
                .set("content_version", 2)
                .setSql("version = version + 1");
        articleMapper.update(null, update);
        given(rustFsUtil.delete(anyString(), anyString())).willReturn(true);

        articleService.deleteArticle(id);

        verify(rustFsUtil).delete(eq(newCover), eq("image"));
        verify(rustFsUtil).delete(eq(ArticleContentKeys.key(newBase, 1)), eq("json"));
        verify(rustFsUtil).delete(eq(ArticleContentKeys.key(newBase, 2)), eq("json"));
        verify(rustFsUtil, never()).delete(eq(oldCover), eq("image"));
        verify(rustFsUtil, never()).delete(eq(ArticleContentKeys.key(oldBase, 1)), eq("json"));
    }
}
