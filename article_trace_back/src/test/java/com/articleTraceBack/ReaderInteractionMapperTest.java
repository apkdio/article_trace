package com.articleTraceBack;

import com.articleTraceBack.mapper.ArticleInteractionMapper;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.mapper.UserMapper;
import com.articleTraceBack.pojo.Article;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import com.articleTraceBack.constant.ArticleState;

/**
 * 点赞 / 收藏两张关联表的约束：唯一索引兜住重复，删文章或删用户时外键级联清理。
 *
 * <pre>mvn test -Dtest=ReaderInteractionMapperTest</pre>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
public class ReaderInteractionMapperTest {

    @Autowired
    private ArticleInteractionMapper interactionMapper;

    @Autowired
    private ArticleMapper articleMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private TestFixtures fixtures;

    private Integer userId;
    private Integer authorId;
    private Integer articleId;

    @AfterEach
    public void tearDown() {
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
        a.setState(ArticleState.PUBLISHED);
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

        assertEquals(1, interactionMapper.insertLikeIfPublished(uid, aid, LocalDateTime.now()));

        assertThrows(DuplicateKeyException.class,
                () -> interactionMapper.insertLikeIfPublished(uid, aid, LocalDateTime.now()));
        assertEquals(1L, interactionMapper.countLikes(aid));
    }

    @Test
    public void duplicateFavoriteIsRejectedByUniqueKey() {
        authorId = fixtures.ensureUser(1);
        userId = fixtures.ensureUser(2);
        articleId = insertArticle(authorId);
        int aid = articleId;
        int uid = userId;

        assertEquals(1, interactionMapper.insertFavoriteIfPublished(uid, aid, LocalDateTime.now()));

        assertThrows(DuplicateKeyException.class,
                () -> interactionMapper.insertFavoriteIfPublished(uid, aid, LocalDateTime.now()));
        assertEquals(1L, interactionMapper.countFavorites(aid));
    }

    /** DATA-3：条件插入只命中已发布文章，未发布 / 不存在时影响 0 行且不抛外键异常 */
    @Test
    public void conditionalInsertOnlyMatchesPublishedArticle() {
        authorId = fixtures.ensureUser(1);
        userId = fixtures.ensureUser(2);
        articleId = insertArticle(authorId);
        int aid = articleId;

        Article toDraft = new Article();
        toDraft.setId(aid);
        toDraft.setState(ArticleState.DRAFT);
        articleMapper.updateById(toDraft);

        assertEquals(0, interactionMapper.insertLikeIfPublished(userId, aid, LocalDateTime.now()));
        assertEquals(0, interactionMapper.insertFavoriteIfPublished(userId, aid, LocalDateTime.now()));
        assertEquals(0, interactionMapper.insertLikeIfPublished(userId, 999999999, LocalDateTime.now()));
        assertEquals(0L, interactionMapper.countLikes(aid));
        assertEquals(0L, interactionMapper.countFavorites(aid));
    }

    @Test
    public void deletingArticleCascadesInteractions() {
        authorId = fixtures.ensureUser(1);
        userId = fixtures.ensureUser(2);
        articleId = insertArticle(authorId);
        int aid = articleId;

        assertEquals(1, interactionMapper.insertLikeIfPublished(userId, aid, LocalDateTime.now()));
        assertEquals(1, interactionMapper.insertFavoriteIfPublished(userId, aid, LocalDateTime.now()));

        articleMapper.deleteById(aid);
        articleId = null;

        assertEquals(0L, interactionMapper.countLikes(aid));
        assertEquals(0L, interactionMapper.countFavorites(aid));
    }

    @Test
    public void deletingUserCascadesInteractions() {
        authorId = fixtures.ensureUser(1);
        userId = fixtures.ensureUser(2);
        articleId = insertArticle(authorId);
        int aid = articleId;

        assertEquals(1, interactionMapper.insertLikeIfPublished(userId, aid, LocalDateTime.now()));
        assertEquals(1, interactionMapper.insertFavoriteIfPublished(userId, aid, LocalDateTime.now()));

        userMapper.deleteById(userId);
        userId = null;

        assertEquals(0L, interactionMapper.countLikes(aid));
        assertEquals(0L, interactionMapper.countFavorites(aid));
    }
}
