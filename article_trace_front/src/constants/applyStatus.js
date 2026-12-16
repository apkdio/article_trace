/** 申请 / 举报记录状态：与后端 ApplyStatus 保持一致 */
export const APPLY_STATUS = Object.freeze({
    PENDING: 0,
    APPROVED: 1,
    /** 举报已处置（与通过同值） */
    HANDLED: 1,
    REJECTED: 2
})

/** 筛选值 → 后端 status 参数；all 传 undefined，axios 会省略该参数（即查全部） */
export const FILTER_TO_STATUS = Object.freeze({
    pending: APPLY_STATUS.PENDING,
    approved: APPLY_STATUS.APPROVED,
    handled: APPLY_STATUS.HANDLED,
    rejected: APPLY_STATUS.REJECTED,
    all: undefined
})
