import {defineStore} from "pinia";
import {ref} from "vue";
import {getAllCategories} from "@/api/category.js";
import {createBusinessError} from "@/utils/requestError.js";

const CACHE_TTL = 60_000

/** 分类列表共享缓存：TTL 内复用、并发单飞，增删改后 force 刷新 */
export const categoryStore = defineStore("categories", () => {
    const list = ref([])
    const loading = ref(false)
    let loadedAt = 0
    let inflight = null
    let seq = 0

    async function load({force = false} = {}) {
        if (!force && loadedAt && Date.now() - loadedAt < CACHE_TTL) {
            return list.value
        }
        if (!force && inflight) return inflight
        const token = ++seq
        loading.value = true
        const current = getAllCategories().then((result) => {
            if (token !== seq) return list.value
            if (result.code !== 0) {
                throw createBusinessError(result.message, "数据获取失败！")
            }
            list.value = result.data || []
            loadedAt = Date.now()
            return list.value
        }).finally(() => {
            if (inflight === current) {
                inflight = null
                loading.value = false
            }
        })
        inflight = current
        return current
    }

    return {list, loading, load}
})
