package com.articleTraceBack;

import com.articleTraceBack.mapper.ArticleFavoriteMapper;
import com.articleTraceBack.mapper.ArticleLikeMapper;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.mapper.UserMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.ArticleFavorite;
import com.articleTraceBack.pojo.ArticleInteractionCount;
import com.articleTraceBack.pojo.ArticleLike;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 点赞 / 收藏两张关联表的约束：唯一索引兜住重复，删文章或删用户时外键级联清理。
 *
 * <pre>mvn test -Dtest=ReaderInteractionMapperTest</pre>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
public class ReaderInteractionMapperTest {

    @Autowired
    private ArticleLikeMapper likeMapper;

    @Autowired
    private ArticleFavoriteMapper favoriteMapper;

    @Autowired
    private ArticleMapper articleMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private TestFixtures fixtures;

    private Integer userId;
    private Integer authorId;
    private Integer articleId;
    private Integer firstArticleId;

    @AfterEach
    public void tearDown() {
        if (firstArticleId != null) {
            articleMapper.deleteById(firstArticleId);
            firstArticleId = null;
        }
        if (articleId != null) {
            articleMapper.deleteById(articleId);
            articleId = null;
        }
        if (userId != null) {
            userMapper.deleteById(userId);
            userId = null;
        }
        if (authorId != null) {
            userMapper.deleteById(authorId);
            authorId = null;
        }
    }

    private int insertArticle(int uid) {
        Article a = new Article();
        a.setTitle("zz-like-" + System.nanoTime() % 100000);
        a.setContentBase("zz-test-like");
        a.setContentVersion(1);
        a.setState(1);
        a.setCreateUser(uid);
        a.setCreateTime(LocalDateTime.now());
        a.setCoverImg("");
        articleMapper.insert(a);
        return a.getId();
    }

    @Test
    public void duplicateLikeIsRejectedByUniqueKey() {
        authorId = fixtures.ensureUser(1);
        userId = fixtures.ensureUser(2);
        articleId = insertArticle(authorId);
        int aid = articleId;
        int uid = userId;

        likeMapper.insert(new ArticleLike(uid, aid, LocalDateTime.now()));

        assertThrows(DuplicateKeyException.class,
                () -> likeMapper.insert(new ArticleLike(uid, aid, LocalDateTime.now())));
        assertEquals(1L, likeMapper.countByArticleId(aid));
    }

    @Test
    public void duplicateFavoriteIsRejectedByUniqueKey() {
        authorId = fixtures.ensureUser(1);
        userId = fixtures.ensureUser(2);
        articleId = insertArticle(authorId);
        int aid = articleId;
        int uid = userId;

        favoriteMapper.insert(new ArticleFavorite(uid, aid, LocalDateTime.now()));

        assertThrows(DuplicateKeyException.class,
                () -> favoriteMapper.insert(new ArticleFavorite(uid, aid, LocalDateTime.now())));
        assertEquals(1L, favoriteMapper.countByArticleId(aid));
    }

    @Test
    public void deletingArticleCascadesInteractions() {
        authorId = fixtures.ensureUser(1);
        userId = fixtures.ensureUser(2);
        articleId = insertArticle(authorId);
        int aid = articleId;

        likeMapper.insert(new ArticleLike(userId, aid, LocalDateTime.now()));
        favoriteMapper.insert(new ArticleFavorite(userId, aid, LocalDateTime.now()));

        articleMapper.deleteById(aid);
        articleId = null;

        assertEquals(0L, likeMapper.countByArticleId(aid));
        assertEquals(0L, favoriteMapper.countByArticleId(aid));
    }

    @Test
    public void deletingUserCascadesInteractions() {
        authorId = fixtures.ensureUser(1);
        userId = fixtures.ensureUser(2);
        articleId = insertArticle(authorId);
        int aid = articleId;

        likeMapper.insert(new ArticleLike(userId, aid, LocalDateTime.now()));
        favoriteMapper.insert(new ArticleFavorite(userId, aid, LocalDateTime.now()));

        userMapper.deleteById(userId);
        userId = null;

        assertEquals(0L, likeMapper.countByArticleId(aid));
        assertEquals(0L, favoriteMapper.countByArticleId(aid));
    }

    @Test
    public void batchCountReturnsPerArticleTotals() {
        authorId = fixtures.ensureUser(1);
        userId = fixtures.ensureUser(2);
        articleId = insertArticle(authorId);
        firstArticleId = insertArticle(authorId);
        int aid = articleId;
        int first = firstArticleId;
        int liker1 = userId;
        int liker2 = fixtures.ensureUser(2);

        try {
            likeMapper.insert(new ArticleLike(liker1, aid, LocalDateTime.now()));
            likeMapper.insert(new ArticleLike(liker2, aid, LocalDateTime.now()));
            likeMapper.insert(new ArticleLike(liker1, first, LocalDateTime.now()));
            favoriteMapper.insert(new ArticleFavorite(liker1, first, LocalDateTime.now()));

            Map<Integer, Long> likeCounts = likeMapper.countByArticleIds(List.of(aid, first)).stream()
                    .collect(Collectors.toMap(ArticleInteractionCount::getArticleId, ArticleInteractionCount::getCnt));
            Map<Integer, Long> favoriteCounts = favoriteMapper.countByArticleIds(List.of(aid, first)).stream()
                    .collect(Collectors.toMap(ArticleInteractionCount::getArticleId, ArticleInteractionCount::getCnt));

            assertEquals(2L, likeCounts.get(aid));
            assertEquals(1L, likeCounts.get(first));
            assertEquals(1L, favoriteCounts.get(first));
            assertEquals(null, favoriteCounts.get(aid), "没有收藏记录的文章不出现在结果里");
        } finally {
            userMapper.deleteById(liker2);
        }
    }
}
