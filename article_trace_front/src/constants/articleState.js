/** 文章状态：与后端 ArticleState 保持一致 */
export const ARTICLE_STATE = Object.freeze({
    DRAFT: 0,
    PUBLISHED: 1,
    PENDING: 2,
    REJECTED: 3
})

/** 状态文案：筛选、列表与预览共用一份 */
export const ARTICLE_STATE_LABELS = Object.freeze({
    [ARTICLE_STATE.DRAFT]: '草稿',
    [ARTICLE_STATE.PUBLISHED]: '已发布',
    [ARTICLE_STATE.PENDING]: '待审核',
    [ARTICLE_STATE.REJECTED]: '已驳回'
})

/** 状态标签配色 */
export const ARTICLE_STATE_TAG_TYPES = Object.freeze({
    [ARTICLE_STATE.DRAFT]: 'primary',
    [ARTICLE_STATE.PUBLISHED]: 'success',
    [ARTICLE_STATE.PENDING]: 'warning',
    [ARTICLE_STATE.REJECTED]: 'danger'
})

/** 状态筛选下拉选项（值保持字符串，与既有查询参数口径一致） */
export const ARTICLE_STATE_OPTIONS = Object.freeze(
    [ARTICLE_STATE.DRAFT, ARTICLE_STATE.PUBLISHED, ARTICLE_STATE.PENDING, ARTICLE_STATE.REJECTED]
        .map(value => ({value: String(value), label: ARTICLE_STATE_LABELS[value]}))
)

export function articleStateLabel(state) {
    return ARTICLE_STATE_LABELS[state] ?? '未知状态'
}

export function articleStateTagType(state) {
    return ARTICLE_STATE_TAG_TYPES[state] ?? 'info'
}
