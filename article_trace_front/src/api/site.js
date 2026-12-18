/**
 * 站点功能开关：/site/features 免登录，界面据此隐藏入口（接口侧另有拒绝，两层都要）。
 * 用原生 fetch 而非 axios：登录页 / 文章页未登录时也会加载，不能被 401 拦截器触发全局登出跳转。
 */
const CACHE_TTL = 60_000
const FETCH_TIMEOUT = 5000
let cached = null
let cachedAt = 0
let inflight = null
let seq = 0

/** 探测失败或字段缺失时的兜底：当作全开 */
const ALL_ON = {
    registerEnabled: true,
    commentEnabled: true,
    authorApplyEnabled: true,
    logoEnabled: true,
    displayName: '文迹',
}

async function fetchFeatures() {
    const controller = new AbortController()
    const timer = setTimeout(() => controller.abort(), FETCH_TIMEOUT)
    try {
        const resp = await fetch('/api/site/features', {signal: controller.signal})
        if (!resp.ok) {
            // 不缓存失败结果：下次进页面还能再试一次
            return {features: ALL_ON, cacheable: false}
        }
        const body = await resp.json()
        if (!(body && body.code === 0 && body.data)) {
            return {features: ALL_ON, cacheable: false}
        }
        return {features: {...ALL_ON, ...body.data}, cacheable: true}
    } catch (e) {
        // 探测不了就按全开处理：宁可多显示一个入口（后端还会拒），
        // 也不要因为一次网络抖动把本地开发的功能全藏起来
        return {features: ALL_ON, cacheable: false}
    } finally {
        clearTimeout(timer)
    }
}

export function getSiteFeatures({force = false} = {}) {
    if (!force && cached && Date.now() - cachedAt < CACHE_TTL) {
        return Promise.resolve(cached)
    }
    if (!force && inflight) return inflight
    const token = ++seq
    const current = fetchFeatures().then(({features, cacheable}) => {
        // 强制刷新时旧请求可能晚到，只有最新那次成功响应允许写缓存
        if (cacheable && token === seq) {
            cached = features
            cachedAt = Date.now()
        }
        return features
    }).finally(() => {
        if (inflight === current) inflight = null
    })
    inflight = current
    return current
}
