package com.articleTraceBack.Service;

import com.articleTraceBack.pojo.SearchResult;

public interface SearchService {

    /** 站内搜索：agent 可用走混合召回，否则按标题匹配 */
    SearchResult search(String keyword, Integer categoryId, int pageNum, int pageSize);
}
