package com.articleTraceBack;

import com.articleTraceBack.Service.ArticleService;
import com.articleTraceBack.exception.ForbiddenException;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.pojo.Article;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import com.articleTraceBack.constant.ArticleState;

/**
 * 历史版本只对作者本人开放：别的作者、站长读别人的历史都必须 403。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "notification.mail.enabled=false")
public class ArticleHistoryAccessTest {

    @Autowired
    private ArticleService articleService;
    @Autowired
    private ArticleMapper articleMapper;
    @Autowired
    private TestFixtures fixtures;

    @Test
    public void historyIsOwnerOnly() {
        int owner = fixtures.ensureUser(1);
        int other = fixtures.ensureUser(1);
        int master = fixtures.ensureUser(0);

        Article article = new Article();
        article.setTitle("zz-hist-" + System.nanoTime());
        article.setContentBase("zz-access-" + System.nanoTime());
        article.setContentVersion(0);
        article.setContentDraftVersion(1);
        article.setState(ArticleState.DRAFT);
        article.setCreateUser(owner);
        article.setCreateTime(LocalDateTime.now());
        articleMapper.insert(article);
        Integer id = article.getId();
        try {
            assertThrows(ForbiddenException.class, () -> articleService.listHistory(id, other));
            assertThrows(ForbiddenException.class, () -> articleService.listHistory(id, master));
            assertThrows(ForbiddenException.class, () -> articleService.readHistory(id, 1, other));
            // 本人读：还没发布过版本，返回空列表即可（不触发对象存储读取）
            assertDoesNotThrow(() -> assertEquals(0, articleService.listHistory(id, owner).size()));
        } finally {
            articleMapper.deleteById(id);
        }
    }
}
