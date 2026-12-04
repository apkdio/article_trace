package com.articleTraceBack;

import com.articleTraceBack.Service.SearchServiceImpl;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.SearchItem;
import com.articleTraceBack.pojo.SearchResult;
import com.articleTraceBack.rpc.ArticleAgentClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 搜索降级路径的真实 SQL：只命中已发布文章，且回表字段能拼出列表项。
 *
 * <pre>mvn test -Dtest=SearchFallbackDbTest</pre>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
public class SearchFallbackDbTest {

    private static final int AUTHOR = 1;

    @Autowired
    private ArticleMapper articleMapper;

    @Autowired
    private SearchServiceImpl searchService;

    @Autowired
    private TestFixtures fixtures;

    @MockitoBean
    private RustFsUtil rustFsUtil;

    /** agent 不可用（这里不启动 agent），搜索必须自动降级为标题匹配 */
    @MockitoBean
    private ArticleAgentClient agentClient;

    private int insertArticle(int userId, String title, int state) {
        Article a = new Article();
        a.setTitle(title);
        a.setContent("zz-test-search.json");
        a.setState(state);
        a.setCreateUser(userId);
        a.setCreateTime(LocalDateTime.now());
        a.setCoverImg("");
        articleMapper.insert(a);
        return a.getId();
    }

    private String keyword() {
        String t = String.valueOf(System.nanoTime());
        return "zz搜索" + t.substring(t.length() - 6);
    }

    @Test
    public void titleFallbackOnlyReturnsPublished() {
        int uid = fixtures.ensureUser(AUTHOR);
        String keyword = keyword();
        int publishedId = insertArticle(uid, keyword + "已发布", 1);
        int draftId = insertArticle(uid, keyword + "草稿", 0);
        try {
            assertEquals(1, articleMapper.countPublishedByTitle(keyword, null),
                    "标题匹配只应命中已发布的那篇");

            List<Article> rows = articleMapper.searchPublishedByTitle(keyword, null, 0, 10);
            assertEquals(List.of(publishedId), rows.stream().map(Article::getId).toList());

            SearchResult result = searchService.search(keyword, null, 1, 10);
            assertEquals(SearchServiceImpl.MODE_TITLE, result.getMode(),
                    "agent 不可用时必须降级为标题匹配");
            assertEquals(1, result.getTotal());
            SearchItem item = result.getItems().get(0);
            assertEquals(publishedId, item.getId());
            assertTrue(item.getTitle().contains(keyword));
        } finally {
            articleMapper.deleteBatchIds(List.of(publishedId, draftId));
        }
    }

    @Test
    public void summariesByIdsKeepListFields() {
        int uid = fixtures.ensureUser(AUTHOR);
        String keyword = keyword();
        int id = insertArticle(uid, keyword + "回表", 1);
        try {
            List<Article> rows = articleMapper.findPublishedSummariesByIds(List.of(id));
            assertEquals(1, rows.size());
            Article row = rows.get(0);
            assertEquals(id, row.getId());
            assertTrue(row.getTitle().contains(keyword));
            assertEquals("未分类", row.getCategoryName(), "没有分类时列表字段给默认名");
            assertTrue(row.getCreateUserName() != null && !row.getCreateUserName().isBlank());
        } finally {
            articleMapper.deleteById(id);
        }
    }
}
