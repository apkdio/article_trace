/**
 * 会话失效标记：令牌在 HttpOnly Cookie 里，这里只记「401 已处理」，避免并发 401 弹一串提示并连续跳转。
 * 刻意用模块级变量而非 pinia persist：必须随刷新重置，否则刷新后首次 401 会被静默吞掉。
 */
let handled = false
let lastForbiddenKey = ''
let lastForbiddenAt = 0
const LOGOUT_PENDING_KEY = 'article_trace_logout_pending'

export function isAuthHandled() {
    return handled
}

export function markAuthHandled() {
    handled = true
}

/** 登录成功后调用，让下一次会话失效还能正常提示 */
export function resetAuthHandled() {
    handled = false
    resetForbiddenToast()
}

/** 同一请求路径的相同 403 短时间只提示一次，避免并发请求连弹 */
export function shouldShowForbiddenToast(key, windowMs = 800) {
    const now = Date.now()
    if (key === lastForbiddenKey && now - lastForbiddenAt < windowMs) return false
    lastForbiddenKey = key
    lastForbiddenAt = now
    return true
}

export function resetForbiddenToast() {
    lastForbiddenKey = ''
    lastForbiddenAt = 0
}

/** 本地登出标记：服务端登出未确认时，阻止刷新/引导凭旧 Cookie 自动恢复登录态 */
export function markLogoutPending() {
    if (typeof localStorage === 'undefined') return
    try {
        localStorage.setItem(LOGOUT_PENDING_KEY, '1')
    } catch {
        // 存储不可用时只做本地清理
    }
}

export function clearLogoutPending() {
    if (typeof localStorage === 'undefined') return
    try {
        localStorage.removeItem(LOGOUT_PENDING_KEY)
    } catch {
        // 忽略存储异常
    }
}

export function isLogoutPending() {
    if (typeof localStorage === 'undefined') return false
    try {
        return localStorage.getItem(LOGOUT_PENDING_KEY) === '1'
    } catch {
        return false
    }
}
