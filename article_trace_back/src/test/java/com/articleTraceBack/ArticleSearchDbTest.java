package com.articleTraceBack;

import com.articleTraceBack.Service.ArticleService;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.PageBean;
import com.articleTraceBack.rpc.ArticleAgentClient;
import com.articleTraceBack.rpc.gen.MatchedArticle;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

/**
 * 公开列表的三条路径：无关键词走 SQL 列表；有词时 agent 可用走混合召回、不可用降级为标题匹配。
 *
 * <pre>mvn test -Dtest=ArticleSearchDbTest</pre>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
public class ArticleSearchDbTest {

    private static final int AUTHOR = 1;

    @Autowired
    private ArticleService articleService;

    @Autowired
    private ArticleMapper articleMapper;

    @Autowired
    private TestFixtures fixtures;

    @MockitoBean
    private RustFsUtil rustFsUtil;

    @MockitoBean
    private ArticleAgentClient agentClient;

    private int insertArticle(int userId, String title, int state, LocalDateTime createTime) {
        Article a = new Article();
        a.setTitle(title);
        a.setContentBase("zz-test-search");
        if (Integer.valueOf(1).equals(state)) {
            a.setContentVersion(1);
        } else {
            a.setContentDraftVersion(1);
        }
        a.setState(state);
        a.setCreateUser(userId);
        a.setCreateTime(createTime);
        a.setCoverImg("");
        articleMapper.insert(a);
        return a.getId();
    }

    private String keyword() {
        String t = String.valueOf(System.nanoTime());
        return "zz搜索" + t.substring(t.length() - 6);
    }

    @Test
    public void keywordFallsBackToTitleWhenAgentUnavailable() {
        int uid = fixtures.ensureUser(AUTHOR);
        String keyword = keyword();
        int publishedId = insertArticle(uid, keyword + "已发布", 1, LocalDateTime.now());
        int draftId = insertArticle(uid, keyword + "草稿", 0, LocalDateTime.now());
        given(rustFsUtil.getContent(anyString())).willReturn("");
        try {
            PageBean<Article> page = articleService.findAllArticlesInPublic(1, 10, null, 1, keyword, 0, null);

            assertEquals("title", page.getMode(), "agent 不可用时必须降级为标题匹配");
            assertEquals(1, page.getTotal(), "只应命中已发布的那篇");
            assertEquals(List.of(publishedId), page.getItems().stream().map(Article::getId).toList());
        } finally {
            articleMapper.deleteBatchIds(List.of(publishedId, draftId));
        }
    }

    @Test
    public void listWithoutKeywordKeepsLegacyPath() {
        int uid = fixtures.ensureUser(AUTHOR);
        String keyword = keyword();
        int id = insertArticle(uid, keyword + "列表", 1, LocalDateTime.now());
        given(rustFsUtil.getContent(anyString())).willReturn("正文摘要");
        try {
            PageBean<Article> page = articleService.findAllArticlesInPublic(1, 10, null, 1, null, null, null);

            assertNull(page.getMode(), "没有关键词时不带检索模式");
            assertTrue(page.getTotal() > 0);
            assertTrue(page.getItems().stream().anyMatch(a -> a.getId() == id));
            assertTrue(page.getItems().stream().filter(a -> a.getId() == id)
                    .allMatch(a -> "正文摘要".equals(a.getContent())), "列表仍读正文摘要");
        } finally {
            articleMapper.deleteById(id);
        }
    }

    @Test
    public void hybridKeepsRecallOrderAndUsesSnippet() {
        int uid = fixtures.ensureUser(AUTHOR);
        String keyword = keyword();
        LocalDateTime now = LocalDateTime.now();
        int olderId = insertArticle(uid, keyword + "旧", 1, now.minusHours(2));
        int newerId = insertArticle(uid, keyword + "新", 1, now);
        given(agentClient.isEnabled()).willReturn(true);
        given(agentClient.search(anyString(), any(), anyInt())).willReturn(List.of(
                MatchedArticle.newBuilder().setId(newerId).setSnippet("召回片段").build(),
                MatchedArticle.newBuilder().setId(olderId).setSnippet("另一段").build()));
        try {
            PageBean<Article> page = articleService.findAllArticlesInPublic(1, 10, null, 1, keyword, 0, null);

            assertEquals("hybrid", page.getMode());
            assertEquals(2, page.getTotal());
            assertEquals(List.of(newerId, olderId),
                    page.getItems().stream().map(Article::getId).toList(), "顺序应与召回一致");
            assertEquals("召回片段", page.getItems().get(0).getContent(), "摘要直接用召回片段");
        } finally {
            articleMapper.deleteBatchIds(List.of(olderId, newerId));
        }
    }
}
