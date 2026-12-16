package com.articleTraceBack.pojo;

import lombok.Data;

/** 批量计数结果：某篇文章的点赞数 / 收藏数 */
@Data
public class ArticleInteractionCount {
    private Integer articleId;
    private Long cnt;
}
