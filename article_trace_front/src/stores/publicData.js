import {defineStore} from "pinia";
import {ref} from "vue";
import {getMasterInfoService, getTopArticlesService} from "@/api/article.js";
import {createBusinessError} from "@/utils/requestError.js";

const CACHE_TTL = 60_000

/** 公共展示数据：TTL 缓存 + 并发单飞，避免门户与详情页重复拉热榜/站长信息 */
function createCachedResource(fetcher, initialValue) {
    const data = ref(initialValue)
    let loadedAt = 0
    let inflight = null
    let seq = 0

    async function load({force = false} = {}) {
        if (!force && loadedAt && Date.now() - loadedAt < CACHE_TTL) {
            return data.value
        }
        if (!force && inflight) return inflight
        const token = ++seq
        const current = fetcher().then((result) => {
            if (token !== seq) return data.value
            if (result.code !== 0) {
                throw createBusinessError(result.message, "服务器响应失败！")
            }
            data.value = result.data ?? initialValue
            loadedAt = Date.now()
            return data.value
        }).finally(() => {
            if (inflight === current) inflight = null
        })
        inflight = current
        return current
    }

    return {data, load}
}

export const publicDataStore = defineStore("publicData", () => {
    const hot = createCachedResource(getTopArticlesService, [])
    const master = createCachedResource(getMasterInfoService, {})
    return {
        hotArticles: hot.data,
        masterInfo: master.data,
        loadHotArticles: hot.load,
        loadMasterInfo: master.load,
    }
})
