package com.articleTraceBack.pojo;

import lombok.Data;

/**
 * 时光机里的一版正文。列表只带元数据，取单版时才填 content。
 */
@Data
public class ArticleHistoryEntry {

    private Integer contentVersion;
    private String title;
    private String savedAt;
    private boolean current;
    private String content;
}
