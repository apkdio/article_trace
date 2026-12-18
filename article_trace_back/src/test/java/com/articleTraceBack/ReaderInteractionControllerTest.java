package com.articleTraceBack;

import com.articleTraceBack.Utils.CurrentUser;

import com.articleTraceBack.Controller.ArticleController;
import com.articleTraceBack.Controller.UserController;
import com.articleTraceBack.Service.ArticleService;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.Utils.ThreadLocalUtil;
import com.articleTraceBack.exception.BusinessException;
import com.articleTraceBack.exception.NotLoggedInException;
import com.articleTraceBack.mapper.ArticleInteractionMapper;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.mapper.CategoryMapper;
import com.articleTraceBack.mapper.UserMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.PageBean;
import com.articleTraceBack.pojo.Result;
import com.articleTraceBack.pojo.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import com.articleTraceBack.constant.ArticleState;

/**
 * 点赞 / 收藏服务与接口：幂等、未发布不可操作、我的收藏过滤与搜索、详情补计数、登录校验。
 *
 * <pre>mvn test -Dtest=ReaderInteractionControllerTest</pre>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
public class ReaderInteractionControllerTest {

    private static final int ROLE_AUTHOR = CurrentUser.ROLE_AUTHOR;
    private static final int ROLE_READER = CurrentUser.ROLE_READER;

    @Autowired
    private ArticleController articleController;

    @Autowired
    private UserController userController;

    @Autowired
    private ArticleService articleService;

    @Autowired
    private ArticleInteractionMapper interactionMapper;

    @Autowired
    private ArticleMapper articleMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private CategoryMapper categoryMapper;

    @Autowired
    private TestFixtures fixtures;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private RustFsUtil rustFsUtil;

    private final List<Integer> articleIds = new ArrayList<>();
    private final List<Integer> userIds = new ArrayList<>();
    private Integer categoryId;

    @AfterEach
    public void tearDown() {
        ThreadLocalUtil.remove();
        for (Integer id : articleIds) {
            articleMapper.deleteById(id);
        }
        articleIds.clear();
        for (Integer id : userIds) {
            userMapper.deleteById(id);
        }
        userIds.clear();
        if (categoryId != null) {
            categoryMapper.deleteById(categoryId);
            categoryId = null;
        }
    }

    private int newUser(int type) {
        int id = fixtures.ensureUser(type);
        userIds.add(id);
        return id;
    }

    private void loginAs(int userId, int type) {
        Map<String, Object> userInfo = new HashMap<>();
        userInfo.put("id", userId);
        userInfo.put("name", "zz-test-" + userId);
        userInfo.put("type", type);
        ThreadLocalUtil.set(userInfo);
    }

    private Article newArticle(int authorId, String title, int state) {
        Article a = new Article();
        a.setTitle(title);
        a.setContentBase("zz-test-interaction");
        if (state == 1) {
            a.setContentVersion(1);
        } else {
            a.setContentDraftVersion(1);
        }
        a.setState(state);
        a.setCreateUser(authorId);
        a.setCreateTime(LocalDateTime.now());
        a.setCoverImg("");
        a.setCategoryId(categoryId);
        articleMapper.insert(a);
        articleIds.add(a.getId());
        return a;
    }

    private String uniqueTag() {
        String t = String.valueOf(System.nanoTime());
        return t.substring(t.length() - 5);
    }

    @Test
    public void likeAndUnlikeAreIdempotent() {
        int author = newUser(ROLE_AUTHOR);
        int reader = newUser(ROLE_READER);
        Article a = newArticle(author, "zz赞测试", 1);
        loginAs(reader, ROLE_READER);

        Result<Map<String, Object>> first = articleController.like(a.getId());
        assertEquals(0, first.getCode());
        assertEquals(true, first.getData().get("liked"));
        assertEquals(1L, first.getData().get("likeCount"));

        Result<Map<String, Object>> again = articleController.like(a.getId());
        assertEquals(true, again.getData().get("liked"));
        assertEquals(1L, again.getData().get("likeCount"), "重复点赞不重复计数");

        Result<Map<String, Object>> off = articleController.unlike(a.getId());
        assertEquals(false, off.getData().get("liked"));
        assertEquals(0L, off.getData().get("likeCount"));

        Result<Map<String, Object>> offAgain = articleController.unlike(a.getId());
        assertEquals(false, offAgain.getData().get("liked"), "取消未点赞不报错");
        assertEquals(0L, offAgain.getData().get("likeCount"));
    }

    @Test
    public void favoriteAndUnfavoriteAreIdempotent() {
        int author = newUser(ROLE_AUTHOR);
        int reader = newUser(ROLE_READER);
        Article a = newArticle(author, "zz收藏测试", 1);
        loginAs(reader, ROLE_READER);

        Result<Map<String, Object>> first = articleController.favorite(a.getId());
        assertEquals(0, first.getCode());
        assertEquals(true, first.getData().get("favorited"));
        assertEquals(1L, first.getData().get("favoriteCount"));

        Result<Map<String, Object>> again = articleController.favorite(a.getId());
        assertEquals(true, again.getData().get("favorited"));
        assertEquals(1L, again.getData().get("favoriteCount"), "重复收藏不重复计数");

        Result<Map<String, Object>> off = articleController.unfavorite(a.getId());
        assertEquals(false, off.getData().get("favorited"));
        assertEquals(0L, off.getData().get("favoriteCount"));

        Result<Map<String, Object>> offAgain = articleController.unfavorite(a.getId());
        assertEquals(false, offAgain.getData().get("favorited"), "取消未收藏不报错");
        assertEquals(0L, offAgain.getData().get("favoriteCount"));
    }

    @Test
    public void unpublishedOrMissingArticlesAreRejected() {
        int author = newUser(ROLE_AUTHOR);
        int reader = newUser(ROLE_READER);
        List<Article> hidden = List.of(
                newArticle(author, "zz草稿", 0),
                newArticle(author, "zz待审", 2),
                newArticle(author, "zz驳回", 3));
        loginAs(reader, ROLE_READER);

        for (Article a : hidden) {
            for (Runnable op : List.<Runnable>of(
                    () -> articleController.like(a.getId()),
                    () -> articleController.unlike(a.getId()),
                    () -> articleController.favorite(a.getId()),
                    () -> articleController.unfavorite(a.getId()))) {
                BusinessException ex = assertThrows(BusinessException.class, op::run);
                assertEquals("文章不存在！", ex.getMessage(), "未发布文章与不存在同一句话");
            }
        }

        BusinessException missing = assertThrows(BusinessException.class,
                () -> articleController.like(999999999));
        assertEquals("文章不存在！", missing.getMessage());
    }

    @Test
    public void unauthenticatedInteractionIsRejected() {
        int author = newUser(ROLE_AUTHOR);
        Article a = newArticle(author, "zz匿名测试", 1);
        ThreadLocalUtil.remove();

        assertThrows(NotLoggedInException.class, () -> articleController.like(a.getId()));
        assertThrows(NotLoggedInException.class, () -> articleController.favorite(a.getId()));
        assertThrows(NotLoggedInException.class, () -> userController.favorites(1, 10, null, null));
    }

    @Test
    public void favoritesListFiltersByStateAndSearchesByTitleOrAuthor() {
        int author = newUser(ROLE_AUTHOR);
        int reader = newUser(ROLE_READER);
        int otherReader = newUser(ROLE_READER);
        categoryId = fixtures.ensureCategory(author);
        String token = "zz藏" + uniqueTag();
        String authorNick = userMapper.selectById(author).getNickname();

        Article a1 = newArticle(author, token + "-甲", 1);
        Article a2 = newArticle(author, token + "-乙", 1);
        Article a3 = newArticle(author, "zz无关" + uniqueTag(), 1);
        Article hidden = newArticle(author, token + "-草稿", 1);

        loginAs(reader, ROLE_READER);
        articleController.favorite(hidden.getId());
        // 模拟「收藏后作者撤回」：收藏记录还在，但列表不应展示
        Article toDraft = new Article();
        toDraft.setId(hidden.getId());
        toDraft.setState(ArticleState.DRAFT);
        articleMapper.updateById(toDraft);
        articleController.favorite(a1.getId());
        articleController.favorite(a3.getId());
        articleController.favorite(a2.getId());
        articleController.like(a1.getId());

        PageBean<Article> all = userController.favorites(1, 10, null, null).getData();
        assertEquals(3, all.getTotal(), "草稿不进入收藏列表");
        assertEquals(List.of(a2.getId(), a3.getId(), a1.getId()),
                all.getItems().stream().map(Article::getId).toList(), "按收藏时间倒序");
        Article firstItem = all.getItems().getFirst();
        assertNotNull(firstItem.getFavoriteTime());
        assertEquals(authorNick, firstItem.getCreateUserName());
        assertNotNull(firstItem.getCategoryName());
        assertEquals(0L, firstItem.getViews());
        assertEquals(0L, firstItem.getLikeCount());
        assertEquals(1L, firstItem.getFavoriteCount());
        assertNull(firstItem.getLiked(), "收藏列表不返回详情页才需要的当前用户点赞状态");
        assertNull(firstItem.getFavorited(), "收藏列表不返回详情页才需要的当前用户收藏状态");
        Article likedFavorite = all.getItems().get(2);
        assertEquals(a1.getId(), likedFavorite.getId());
        assertEquals(1L, likedFavorite.getLikeCount());
        assertEquals(1L, likedFavorite.getFavoriteCount());

        PageBean<Article> byTitle = userController.favorites(1, 10, token, 0).getData();
        assertEquals(2, byTitle.getTotal(), "只在自己收藏范围内按标题过滤，草稿不算");
        assertEquals(2, byTitle.getItems().size());
        assertTrue(byTitle.getItems().stream().allMatch(i -> i.getTitle().contains(token)));

        PageBean<Article> defaultType = userController.favorites(1, 10, token, null).getData();
        assertEquals(2, defaultType.getTotal(), "带词不指定类型按标题处理");

        PageBean<Article> byAuthor = userController.favorites(1, 10, authorNick, 1).getData();
        assertEquals(3, byAuthor.getTotal(), "按作者昵称命中全部已发布收藏");

        PageBean<Article> noMatch = userController.favorites(1, 10, "zz肯定搜不到" + uniqueTag(), 0).getData();
        assertEquals(0, noMatch.getTotal());
        assertTrue(noMatch.getItems().isEmpty());

        loginAs(otherReader, ROLE_READER);
        assertEquals(0, userController.favorites(1, 10, null, null).getData().getTotal(), "不返回别人的收藏");
    }

    @Test
    public void unpublishingHidesFavoriteAndRepublishingRestoresIt() {
        int author = newUser(ROLE_AUTHOR);
        int reader = newUser(ROLE_READER);
        Article a = newArticle(author, "zz下架恢复", 1);
        loginAs(reader, ROLE_READER);
        articleController.favorite(a.getId());
        assertEquals(1, userController.favorites(1, 10, null, null).getData().getTotal());

        Article toPending = new Article();
        toPending.setId(a.getId());
        toPending.setState(ArticleState.PENDING);
        articleMapper.updateById(toPending);
        assertEquals(0, userController.favorites(1, 10, null, null).getData().getTotal(),
                "撤回待审期间从收藏列表消失");

        Article backPublished = new Article();
        backPublished.setId(a.getId());
        backPublished.setState(ArticleState.PUBLISHED);
        articleMapper.updateById(backPublished);
        assertEquals(1, userController.favorites(1, 10, null, null).getData().getTotal(),
                "重新发布后自动回来");
    }

    @Test
    public void detailExposesCountsAndViewerState() {
        int author = newUser(ROLE_AUTHOR);
        int reader = newUser(ROLE_READER);
        int other = newUser(ROLE_READER);
        Article a = newArticle(author, "zz详情互动", 1);
        given(rustFsUtil.getContent(anyString())).willReturn("");

        ThreadLocalUtil.remove();
        Article anonymous = articleController.getArticleById(a.getId()).getData();
        assertEquals(0L, anonymous.getLikeCount());
        assertEquals(0L, anonymous.getFavoriteCount());
        assertEquals(false, anonymous.getLiked());
        assertEquals(false, anonymous.getFavorited());
        assertNotNull(anonymous.getWriterInfo(), "详情内联作者资料，前端不再单独请求作者接口");
        assertEquals(author, anonymous.getWriterInfo().getId());

        loginAs(reader, ROLE_READER);
        articleController.like(a.getId());
        articleController.favorite(a.getId());
        Article mine = articleController.getArticleById(a.getId()).getData();
        assertEquals(1L, mine.getLikeCount());
        assertEquals(1L, mine.getFavoriteCount());
        assertEquals(true, mine.getLiked());
        assertEquals(true, mine.getFavorited());
        var mineJson = objectMapper.valueToTree(mine);
        assertFalse(mineJson.has("createUser"), "详情响应不再外露创建人 id");
        assertFalse(mineJson.has("createUserName"), "详情响应不再外露创建人昵称");
        assertFalse(mineJson.has("authorUsername"), "内部作者登录名不参与 JSON 输出");
        assertEquals(author, mineJson.get("writerInfo").get("id").asInt(),
                "详情通过 writerInfo 提供作者 id");

        loginAs(other, ROLE_READER);
        Article others = articleController.getArticleById(a.getId()).getData();
        assertEquals(1L, others.getLikeCount());
        assertEquals(1L, others.getFavoriteCount());
        assertEquals(false, others.getLiked(), "别人点过不算自己点过");
        assertEquals(false, others.getFavorited());
    }

    @Test
    public void concurrentLikesOnlyInsertOnce() throws Exception {
        int author = newUser(ROLE_AUTHOR);
        int reader = newUser(ROLE_READER);
        Article a = newArticle(author, "zz并发点赞", 1);

        List<Map<String, Object>> results = runConcurrently(
                () -> articleService.like(a.getId(), reader),
                () -> articleService.like(a.getId(), reader));
        assertTrue(results.stream().allMatch(r -> Boolean.TRUE.equals(r.get("liked"))));
        assertEquals(1L, interactionMapper.countLikes(a.getId()), "并发点赞只落一条");
    }

    @Test
    public void concurrentFavoritesOnlyInsertOnce() throws Exception {
        int author = newUser(ROLE_AUTHOR);
        int reader = newUser(ROLE_READER);
        Article a = newArticle(author, "zz并发收藏", 1);

        List<Map<String, Object>> results = runConcurrently(
                () -> articleService.favorite(a.getId(), reader),
                () -> articleService.favorite(a.getId(), reader));
        assertTrue(results.stream().allMatch(r -> Boolean.TRUE.equals(r.get("favorited"))));
        assertEquals(1L, interactionMapper.countFavorites(a.getId()), "并发收藏只落一条");
    }

    private List<Map<String, Object>> runConcurrently(Callable<Map<String, Object>> t1,
                                                     Callable<Map<String, Object>> t2) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        try {
            List<Callable<Map<String, Object>>> tasks = List.of(
                    () -> { barrier.await(); return t1.call(); },
                    () -> { barrier.await(); return t2.call(); });
            List<Future<Map<String, Object>>> futures = pool.invokeAll(tasks);
            List<Map<String, Object>> out = new ArrayList<>();
            for (Future<Map<String, Object>> f : futures) {
                out.add(f.get());
            }
            return out;
        } finally {
            pool.shutdownNow();
        }
    }
}
