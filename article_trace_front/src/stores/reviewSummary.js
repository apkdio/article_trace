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
        // 有在途请求先复用它，避免强制刷新进行中又被旧缓存直接挡回去
        if (!force && inflight) return inflight
        if (!force && maxAge > 0 && lastFetchedAt && Date.now() - lastFetchedAt < maxAge) {
            return Promise.resolve(counts.value)
        }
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

    /** 登出/换号时清空缓存与在途请求，避免把上一个账号的待办数带给新账号 */
    function clear() {
        seq += 1
        inflight = null
        lastFetchedAt = 0
        counts.value = {...EMPTY_COUNTS}
    }

    /** 五类合计，菜单角标用 */
    function total() {
        return Object.values(counts.value).reduce((sum, n) => sum + (n || 0), 0)
    }

    // 登出 / 401 / 换账号时由 userInfoStore 广播，避免沿用上一账号的待办数
    if (typeof window !== 'undefined') {
        window.addEventListener('auth:session-cleared', clear)
    }

    return {counts, refresh, clear, total}
})
