package com.articleTraceBack;

import com.articleTraceBack.Service.SearchServiceImpl;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.SearchItem;
import com.articleTraceBack.pojo.SearchResult;
import com.articleTraceBack.rpc.ArticleAgentClient;
import com.articleTraceBack.rpc.gen.MatchedArticle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 搜索的降级口径：agent 可用走混合召回并保持召回顺序，不可用时降级为标题匹配，
 * 连续失败进入熔断后不再等待 gRPC。
 */
@ExtendWith(MockitoExtension.class)
public class SearchServiceTest {

    @Mock
    private ArticleAgentClient agentClient;

    @Mock
    private ArticleMapper articleMapper;

    private SearchServiceImpl searchService;

    @BeforeEach
    void setUp() {
        searchService = new SearchServiceImpl(agentClient, articleMapper);
    }

    private Article row(int id, String title) {
        Article a = new Article();
        a.setId(id);
        a.setTitle(title);
        a.setCategoryName("随笔");
        a.setCreateUserName("站长");
        a.setViews(10L);
        a.setCreateTime(LocalDateTime.now());
        return a;
    }

    private MatchedArticle hit(int id, String snippet) {
        return MatchedArticle.newBuilder().setId(id).setTitle("t" + id).setSnippet(snippet).build();
    }

    @Test
    public void hybridKeepsRecallOrder() {
        given(agentClient.isEnabled()).willReturn(true);
        given(agentClient.search(anyString(), any(), anyInt()))
                .willReturn(List.of(hit(7, "命中的正文片段"), hit(3, "另一段")));
        given(articleMapper.findPublishedSummariesByIds(anyList()))
                .willReturn(List.of(row(3, "旧文章"), row(7, "新文章")));

        SearchResult result = searchService.search("机器学习", null, 1, 10);

        assertEquals(SearchServiceImpl.MODE_HYBRID, result.getMode());
        assertEquals(2, result.getTotal());
        assertEquals(List.of(7, 3), result.getItems().stream().map(SearchItem::getId).toList(),
                "结果顺序应跟召回顺序一致，而不是回表顺序");
        assertEquals("命中的正文片段", result.getItems().get(0).getSnippet());
    }

    @Test
    public void fallsBackToTitleWhenAgentFails() {
        given(agentClient.isEnabled()).willReturn(true);
        given(agentClient.search(anyString(), any(), anyInt())).willReturn(null);
        given(articleMapper.countPublishedByTitle(eq("机器学习"), isNull())).willReturn(1);
        given(articleMapper.searchPublishedByTitle(eq("机器学习"), isNull(), anyInt(), anyInt()))
                .willReturn(List.of(row(5, "机器学习入门")));

        SearchResult result = searchService.search(" 机器学习 ", null, 1, 10);

        assertEquals(SearchServiceImpl.MODE_TITLE, result.getMode());
        assertEquals(1, result.getTotal());
        assertEquals(5, result.getItems().get(0).getId());
        assertEquals("", result.getItems().get(0).getSnippet(), "降级路径没有正文片段");
    }

    @Test
    public void breakerSkipsAgentAfterRepeatedFailures() {
        given(agentClient.isEnabled()).willReturn(true);
        given(agentClient.search(anyString(), any(), anyInt())).willReturn(null);
        given(articleMapper.countPublishedByTitle(anyString(), any())).willReturn(0);

        for (int i = 0; i < 3; i++) {
            searchService.search("q", null, 1, 10);
        }
        verify(agentClient, times(3)).search(anyString(), any(), anyInt());

        SearchResult result = searchService.search("q", null, 1, 10);

        verify(agentClient, times(3)).search(anyString(), any(), anyInt());
        assertEquals(SearchServiceImpl.MODE_TITLE, result.getMode());
    }

    @Test
    public void titleSearchIsUsableOnItsOwn() {
        given(articleMapper.countPublishedByTitle(eq("读书"), isNull())).willReturn(1);
        given(articleMapper.searchPublishedByTitle(eq("读书"), isNull(), eq(0), eq(10)))
                .willReturn(List.of(row(9, "读书笔记")));

        SearchResult result = searchService.searchByTitle(" 读书 ", null, 1, 10);

        assertEquals(SearchServiceImpl.MODE_TITLE, result.getMode());
        assertEquals(9, result.getItems().get(0).getId());
        verifyNoInteractions(agentClient);
    }

    @Test
    public void blankKeywordSkipsEveryDependency() {
        SearchResult result = searchService.search("   ", null, 1, 10);

        assertEquals(0, result.getTotal());
        assertTrue(result.getItems().isEmpty());
        verifyNoInteractions(agentClient, articleMapper);
    }
}
