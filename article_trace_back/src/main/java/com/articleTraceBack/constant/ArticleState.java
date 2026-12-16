package com.articleTraceBack.constant;

/** 文章状态：0 草稿 / 1 已发布 / 2 待审 / 3 驳回 */
public final class ArticleState {
    public static final int DRAFT = 0;
    public static final int PUBLISHED = 1;
    public static final int PENDING = 2;
    public static final int REJECTED = 3;

    private ArticleState() {
    }
}
