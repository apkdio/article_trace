package com.articleTraceBack.constant;

/** 审核 / 举报记录状态：0 待处理 / 1 通过或已处置 / 2 驳回 */
public final class ApplyStatus {
    public static final int PENDING = 0;
    public static final int APPROVED = 1;
    /** 举报处置通过（status=1），与 APPROVED 同值 */
    public static final int HANDLED = 1;
    public static final int REJECTED = 2;

    private ApplyStatus() {
    }
}
