package com.articleTraceBack.Service;

import com.articleTraceBack.pojo.SearchResult;

public interface SearchService {

    /** 站内搜索：agent 可用走混合召回，否则按标题匹配 */
    SearchResult search(String keyword, Integer categoryId, int pageNum, int pageSize);

    /**
     * 标题匹配（不依赖 agent）：既是 search 的降级路径，也可被别的入口直接复用。
     * 只查已发布文章，按浏览量、发布时间排序。
     */
    SearchResult searchByTitle(String keyword, Integer categoryId, int pageNum, int pageSize);
}
