import axios from "axios";

const HITOKOTO_URL = 'https://v1.hitokoto.cn'
const CACHE_TTL = 60_000
let cached = null
let cachedAt = 0
let inflight = null
let seq = 0

/**
 * 首页一言：成功结果缓存 60 秒并合并并发请求；失败不写缓存，由调用方走本地兜底。
 */
export function getHitokoto({force = false} = {}) {
    if (!force && cached && Date.now() - cachedAt < CACHE_TTL) {
        return Promise.resolve(cached)
    }
    if (!force && inflight) return inflight
    const token = ++seq
    const current = axios.get(HITOKOTO_URL, {timeout: 3000})
        .then(({data}) => {
            if (!data?.hitokoto) {
                throw new Error('一言返回内容为空')
            }
            const result = {
                hitokoto: data.hitokoto,
                from: data.from || '',
            }
            if (token === seq) {
                cached = result
                cachedAt = Date.now()
            }
            return result
        })
        .finally(() => {
            if (inflight === current) inflight = null
        })
    inflight = current
    return current
}
