package com.articleTraceBack.Service;

import com.articleTraceBack.Utils.PageUtil;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.SearchItem;
import com.articleTraceBack.pojo.SearchResult;
import com.articleTraceBack.rpc.ArticleAgentClient;
import com.articleTraceBack.rpc.gen.MatchedArticle;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 站内搜索：agent 可用走混合召回（BM25 + 向量 + RRF），不可用降级为标题匹配。
 * 降级是设计行为而不是异常——搜索只读，agent 挂了也要给出结果，并把模式告诉前端。
 */
@Slf4j
@Service
public class SearchServiceImpl implements SearchService {

    /** 混合召回上限：分页在内存里做，超出部分不返回 */
    private static final int HYBRID_TOP_K = 50;
    /** 连续失败多少次判定 agent 不可用 */
    private static final int BREAKER_THRESHOLD = 3;
    /** 熔断时长：期间直接走降级，不再等 gRPC 超时 */
    private static final long BREAKER_OPEN_MS = 30_000L;
    private static final int MAX_KEYWORD_LENGTH = 50;

    public static final String MODE_HYBRID = "hybrid";
    public static final String MODE_TITLE = "title";

    private final ArticleAgentClient agentClient;
    private final ArticleMapper articleMapper;

    private final AtomicInteger consecutiveFailures = new AtomicInteger();
    private volatile long breakerOpenUntil = 0L;

    public SearchServiceImpl(ArticleAgentClient agentClient, ArticleMapper articleMapper) {
        this.agentClient = agentClient;
        this.articleMapper = articleMapper;
    }

    @Override
    public SearchResult search(String keyword, Integer categoryId, int pageNum, int pageSize) {
        String query = normalizeKeyword(keyword);
        int page = PageUtil.normalizePageNum(pageNum);
        int size = PageUtil.normalizePageSize(pageSize);
        if (query.isEmpty()) {
            return new SearchResult(MODE_TITLE, 0, List.of());
        }
        List<MatchedArticle> hits = searchByAgent(query, categoryId);
        if (hits == null) {
            return searchByTitle(keyword, categoryId, pageNum, pageSize);
        }
        return fromHits(hits, page, size);
    }

    /** 去首尾空白、折叠连续空白并截断：再长的串对召回没有帮助，还会拖慢 SQL 与向量化 */
    private String normalizeKeyword(String keyword) {
        if (keyword == null) {
            return "";
        }
        String q = keyword.trim().replaceAll("\\s+", " ");
        return q.length() > MAX_KEYWORD_LENGTH ? q.substring(0, MAX_KEYWORD_LENGTH) : q;
    }

    /** 返回 null 表示本次走不了混合召回（未启用、熔断中或调用失败） */
    private List<MatchedArticle> searchByAgent(String query, Integer categoryId) {
        if (!agentClient.isEnabled() || System.currentTimeMillis() < breakerOpenUntil) {
            return null;
        }
        List<MatchedArticle> hits = agentClient.search(query, categoryId, HYBRID_TOP_K);
        if (hits == null) {
            recordAgentFailure();
            return null;
        }
        consecutiveFailures.set(0);
        breakerOpenUntil = 0L;
        return hits;
    }

    private void recordAgentFailure() {
        if (consecutiveFailures.incrementAndGet() < BREAKER_THRESHOLD) {
            return;
        }
        consecutiveFailures.set(0);
        breakerOpenUntil = System.currentTimeMillis() + BREAKER_OPEN_MS;
        log.warn("agent search unavailable, fall back to title match for {}ms", BREAKER_OPEN_MS);
    }

    /** 按召回顺序回表拼结果：agent 索引里可能留着已下线的文章，回表后自然过滤 */
    private SearchResult fromHits(List<MatchedArticle> hits, int page, int size) {
        Map<Integer, MatchedArticle> hitById = new LinkedHashMap<>();
        for (MatchedArticle hit : hits) {
            int id = (int) hit.getId();
            if (id > 0) {
                hitById.putIfAbsent(id, hit);
            }
        }
        if (hitById.isEmpty()) {
            return new SearchResult(MODE_HYBRID, 0, List.of());
        }
        Map<Integer, Article> rowById = new HashMap<>();
        for (Article row : articleMapper.findPublishedSummariesByIds(new ArrayList<>(hitById.keySet()))) {
            rowById.put(row.getId(), row);
        }
        List<SearchItem> ordered = new ArrayList<>(hitById.size());
        for (Map.Entry<Integer, MatchedArticle> entry : hitById.entrySet()) {
            Article row = rowById.get(entry.getKey());
            if (row != null) {
                ordered.add(toItem(row, entry.getValue().getSnippet()));
            }
        }
        return new SearchResult(MODE_HYBRID, ordered.size(), slice(ordered, page, size));
    }

    @Override
    public SearchResult searchByTitle(String keyword, Integer categoryId, int pageNum, int pageSize) {
        String query = normalizeKeyword(keyword);
        if (query.isEmpty()) {
            return new SearchResult(MODE_TITLE, 0, List.of());
        }
        int page = PageUtil.normalizePageNum(pageNum);
        int size = PageUtil.normalizePageSize(pageSize);
        int total = articleMapper.countPublishedByTitle(query, categoryId);
        if (total == 0) {
            return new SearchResult(MODE_TITLE, 0, List.of());
        }
        int offset = PageUtil.offset(page, size);
        List<SearchItem> items = new ArrayList<>();
        for (Article row : articleMapper.searchPublishedByTitle(query, categoryId, offset, size)) {
            items.add(toItem(row, ""));
        }
        return new SearchResult(MODE_TITLE, total, items);
    }

    private List<SearchItem> slice(List<SearchItem> items, int page, int size) {
        int from = Math.min((page - 1) * size, items.size());
        int to = Math.min(from + size, items.size());
        return new ArrayList<>(items.subList(from, to));
    }

    private SearchItem toItem(Article row, String snippet) {
        SearchItem item = new SearchItem();
        item.setId(row.getId());
        item.setTitle(row.getTitle());
        item.setCategoryName(row.getCategoryName());
        item.setAuthor(row.getCreateUserName());
        item.setViews(row.getViews() != null ? row.getViews() : 0L);
        item.setCreateTime(row.getCreateTime());
        item.setSnippet(snippet == null ? "" : snippet.trim());
        return item;
    }
}
