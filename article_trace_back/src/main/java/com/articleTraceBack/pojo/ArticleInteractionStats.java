package com.articleTraceBack.pojo;

import lombok.Data;

/** 详情页的互动聚合：全站计数 + 当前登录者是否已操作（匿名时 liked/favorited 为 false） */
@Data
public class ArticleInteractionStats {
    private Long likeCount;
    private Long favoriteCount;
    private Boolean liked;
    private Boolean favorited;
}
