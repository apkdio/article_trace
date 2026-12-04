package com.articleTraceBack.pojo;

import lombok.Data;

import java.time.LocalDateTime;

/** 搜索结果条目：只带列表展示需要的字段，不含正文 */
@Data
public class SearchItem {
    private Integer id;
    private String title;
    private String categoryName;
    private String author;
    private Long views;
    private LocalDateTime createTime;
    private String snippet;   // 混合召回由 agent 给出；标题匹配时为空
}
