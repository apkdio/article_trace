package com.articleTraceBack.constant;

/** 内容长度与上传大小上限（单一来源）：POJO 校验、Controller 校验与前端 constants/limits.js 对齐 */
public final class ContentLimits {
    public static final int USERNAME_MAX = 15;
    public static final int PASSWORD_MAX = 72;

    public static final int TITLE_MAX = 30;
    public static final int CATEGORY_NAME_MAX = 20;
    public static final int CATEGORY_ALIAS_MAX = 30;

    public static final int NICKNAME_MIN = 2;
    public static final int NICKNAME_MAX = 20;
    public static final int SIGNATURE_MAX = 60;

    public static final int COMMENT_MAX = 200;
    public static final int SEARCH_KEYWORD_MAX = 50;

    public static final long COVER_MAX_BYTES = 3L * 1024 * 1024;
    public static final long AVATAR_MAX_BYTES = 2L * 1024 * 1024;

    public static final int VERSION_BATCH_MAX = 50;
    public static final int REVIEW_LOCK_MINUTES = 10;

    private ContentLimits() {
    }
}
