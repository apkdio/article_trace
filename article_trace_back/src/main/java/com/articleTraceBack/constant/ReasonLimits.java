package com.articleTraceBack.constant;

/** 审核 / 举报理由长度上限：与各表 reject_reason / report.reason 的 VARCHAR(200) 对齐 */
public final class ReasonLimits {
    public static final int MAX_REASON_LENGTH = 200;

    private ReasonLimits() {
    }
}
