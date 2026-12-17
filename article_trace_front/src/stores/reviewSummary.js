import {defineStore} from "pinia";
import {ref} from "vue";
import {getReviewSummary} from "@/api/review.js";

const EMPTY_COUNTS = {article: 0, avatar: 0, authorApply: 0, report: 0, profile: 0}

/**
 * 审核中心待办数（五类合计 + 分类型），菜单角标与页面左侧列表共用同一份。
 * 处置成功后 emit('handled') → refresh({force:true})；刻意不做持久化（服务端状态快照）。
 */
export const reviewSummaryStore = defineStore("reviewSummary", () => {
    const counts = ref({...EMPTY_COUNTS})
    let lastFetchedAt = 0
    let inflight = null
    let seq = 0

    /** 拉一次最新计数；失败不抛，保持上一次的值（角标不该因为一次网络抖动清空） */
    function refresh({force = false, maxAge = 0} = {}) {
        if (!force && maxAge > 0 && lastFetchedAt && Date.now() - lastFetchedAt < maxAge) {
            return Promise.resolve(counts.value)
        }
        if (!force && inflight) return inflight
        const token = ++seq
        const current = getReviewSummary().then((res) => {
            if (token !== seq) return counts.value
            if (res.code === 0 && res.data) {
                counts.value = {...EMPTY_COUNTS, ...res.data}
                lastFetchedAt = Date.now()
            }
            return counts.value
        }).catch(() => counts.value).finally(() => {
            if (inflight === current) inflight = null
        })
        inflight = current
        return current
    }

    /** 五类合计，菜单角标用 */
    function total() {
        return Object.values(counts.value).reduce((sum, n) => sum + (n || 0), 0)
    }

    return {counts, refresh, total}
})
