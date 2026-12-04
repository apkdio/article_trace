package com.articleTraceBack.pojo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 搜索结果：mode 告诉前端本次走的是混合召回还是标题匹配 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SearchResult {
    private String mode;
    private int total;
    private List<SearchItem> items;
}
