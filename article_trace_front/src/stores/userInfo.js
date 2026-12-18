import {defineStore} from "pinia";
import {ref} from "vue";
import request from "@/utils/request.js";
import {getUserNowPicSrc} from "@/api/user.js";
import {categoryStore} from "@/stores/category.js";
import {sessionStore} from "@/stores/session.js";
import {clearLogoutPending, isLogoutPending, resetAuthHandled} from "@/utils/session.js";

export const userInfoStore
    = defineStore("userInfo", () => {
        const id = ref()
        const username = ref("")
        const nickname = ref("")
        const email = ref("")
        const createTime = ref("")
        const updateTime = ref("")
        const lastLogin = ref("")
        const userPic = ref("")
        const userPicSrc = ref("")
        const userPicThumbSrc = ref("")
        const articlesTotal = ref(0)
        const categories = ref(0)
        const type = ref()
        const signature = ref("")
        const allArticles = ref()
        const waitTotal = ref(0)
        const accessTotal = ref(0)
        const rejectTotal = ref(0)

        // 会话引导是否已有结论：公开页铃铛等依赖登录态的请求等它完成再挂载
        const sessionReady = ref(false)

        let fetchSeq = 0
        let inflight = null
        let inflightSkipAuthHandler = false
        let logoSeq = 0
        let logoInFlight = false
        let lastFetchedAt = 0
        let lastLogoAt = 0
        let sessionChecked = false
        let lastSessionCheckAt = 0

        function applyUserInfo(data, {includeStats = false, includeAvatar = true} = {}) {
            id.value = data.id
            username.value = data.username
            nickname.value = data.nickname
            email.value = data.email
            createTime.value = data.createTime
            updateTime.value = data.updateTime
            if (includeAvatar) {
                userPic.value = data.userPic
                userPicSrc.value = data.userPicSrc
                userPicThumbSrc.value = data.userPicThumbSrc
            }
            articlesTotal.value = data.articlesTotal
            type.value = data.type
            signature.value = data.signature ?? ""
            if (includeStats) {
                lastLogin.value = data.lastLogin ?? ""
                categories.value = data.categories ?? 0
                allArticles.value = data.allArticles ?? 0
                waitTotal.value = data.waitTotal ?? 0
                accessTotal.value = data.accessTotal ?? 0
                rejectTotal.value = data.rejectTotal ?? 0
            }
        }

        function applyUserLogo(data) {
            userPic.value = data.userPic
            userPicSrc.value = data.userPicSrc
            userPicThumbSrc.value = data.userPicThumbSrc
        }

        const notifyUserRefreshed = () => {
            if (typeof window !== "undefined") {
                window.dispatchEvent(new CustomEvent("auth:user-refreshed"))
            }
        }

        /**
         * 拉整份用户信息：单飞去重 + 请求序号防止旧响应回写。
         * maxAge > 0 且新鲜时返回 null（复用已有 store）。
         */
        function refreshUserInfo({maxAge = 0, skipAuthHandler = false, force = false} = {}) {
            if (!force && maxAge > 0 && lastFetchedAt && Date.now() - lastFetchedAt < maxAge) {
                return Promise.resolve(null)
            }
            // 引导探测与普通请求不共用在途请求，避免 401 处理语义互相污染
            if (!force && inflight && inflightSkipAuthHandler === skipAuthHandler) return inflight
            const seq = ++fetchSeq
            const logoSeqAtStart = logoSeq
            const current = request.get("/user/userInfo", {skipAuthHandler}).then((result) => {
                if (seq !== fetchSeq) return null
                // 请求在途期间头像页提交/重置过：以头像接口结果为准，避免旧快照覆盖新头像
                const includeAvatar = logoSeq === logoSeqAtStart && !logoInFlight
                applyUserInfo(result.data, {includeAvatar})
                lastFetchedAt = Date.now()
                if (includeAvatar) lastLogoAt = lastFetchedAt
                sessionChecked = true
                lastSessionCheckAt = lastFetchedAt
                sessionReady.value = true
                notifyUserRefreshed()
                return result
            }).catch((err) => {
                if (seq !== fetchSeq) return null
                throw err
            }).finally(() => {
                if (inflight === current) {
                    inflight = null
                    inflightSkipAuthHandler = false
                }
            })
            inflight = current
            inflightSkipAuthHandler = skipAuthHandler
            return current
        }

        function fetchUserInfo() {
            // 强制拉整份：登录、改资料后旧快照可能失效，不能复用先前在途请求
            return refreshUserInfo({force: true})
        }

        /** 登录成功但资料尚未拉回：清掉匿名探测缓存与旧在途请求，让后续引导立即重试 */
        function beginLogin() {
            clearLogoutPending()
            window.dispatchEvent(new CustomEvent('auth:session-cleared'))
            fetchSeq += 1
            inflight = null
            inflightSkipAuthHandler = false
            logoSeq += 1
            logoInFlight = false
            sessionChecked = false
            lastSessionCheckAt = 0
            sessionReady.value = false
            resetAuthHandled()
        }

        /**
         * 应用启动 / 受保护路由进入时的会话引导。
         * 未登录（401）静默清理本地缓存，不弹登录提示；网络错误保留本地缓存，下次重试。
         */
        async function bootstrapSession({maxAge = 30_000} = {}) {
            // 服务端登出未确认时，不能凭仍可能存在的 Cookie 把用户自动恢复回来
            if (isLogoutPending()) {
                if (id.value || username.value) {
                    clearSessionState({resetHandled: false})
                } else {
                    sessionChecked = true
                    lastSessionCheckAt = Date.now()
                    sessionReady.value = true
                }
                return false
            }
            if (sessionChecked && Date.now() - lastSessionCheckAt < maxAge) {
                sessionReady.value = true
                return Boolean(id.value)
            }
            try {
                await refreshUserInfo({skipAuthHandler: true})
                if (!id.value) return false
                resetAuthHandled()
                return true
            } catch (err) {
                if (err?.response?.status === 401) {
                    // 不重置 401 去重标记：并发请求已提示过时不要再弹一次
                    clearSessionState({resetHandled: false})
                    return false
                }
                sessionReady.value = true
                return Boolean(id.value)
            }
        }

        /**
         * 只刷新头像三个字段。
         *
         * 头像页提交 / 重置后用它：比 fetchUserInfo 轻，也不会改昵称 / 统计等字段。
         * maxAge 内刚拉过整份用户信息或头像时直接复用，避免启动重复请求。
         */
        async function refreshUserLogo({maxAge = 0} = {}) {
            const freshAt = Math.max(lastFetchedAt, lastLogoAt)
            if (maxAge > 0 && freshAt && Date.now() - freshAt < maxAge) return
            const seq = ++logoSeq
            logoInFlight = true
            try {
                const result = await getUserNowPicSrc()
                if (seq !== logoSeq || result.code !== 0) return
                applyUserLogo(result.data)
                lastLogoAt = Date.now()
            } finally {
                if (seq === logoSeq) logoInFlight = false
            }
        }

        function fetchCategories() {
            return categoryStore().load().then(list => {
                categories.value = list.length
            })
        }
        function fetchArticlesCount() {
            return request.get("/article/count").then(result => {
                allArticles.value = result.data.totalArticles
                waitTotal.value = result.data.waitAccessTotal
                accessTotal.value = result.data.accessTotal
                rejectTotal.value = result.data.rejectTotal
            })
        }

        function setLastLogin(date) {
            lastLogin.value = date
        }

        function clearUserInfo() {
            id.value = null
            username.value = ""
            nickname.value = ""
            email.value = ""
            createTime.value = ""
            updateTime.value = ""
            lastLogin.value = ""
            userPic.value = ""
            userPicSrc.value = ""
            userPicThumbSrc.value = ""
            categories.value = 0
            articlesTotal.value = 0
            type.value = null
            signature.value = ""
            allArticles.value = 0
            waitTotal.value = 0
            rejectTotal.value = 0
            accessTotal.value = 0
        }

        /** 其他标签页登录/登出/改资料后，通过 storage 事件同步本页 store */
        function syncFromStorage(raw) {
            if (raw == null) {
                if (id.value || username.value) clearSessionState()
                return false
            }
            let data
            try {
                data = JSON.parse(raw)
            } catch {
                return Boolean(id.value)
            }
            if (!data || data.id == null || !data.username) {
                if (id.value || username.value) clearSessionState()
                return false
            }
            // 其他标签已写入新快照：作废本页在途请求，避免旧账号/旧资料响应反向覆盖
            fetchSeq += 1
            inflight = null
            inflightSkipAuthHandler = false
            logoSeq += 1
            logoInFlight = false
            const accountSwitched = id.value != null && id.value !== data.id
            if (accountSwitched) {
                sessionStore().clear()
                window.dispatchEvent(new CustomEvent('auth:session-cleared'))
            }
            clearLogoutPending()
            applyUserInfo(data, {includeStats: true})
            const now = Date.now()
            lastFetchedAt = now
            lastLogoAt = now
            sessionChecked = true
            lastSessionCheckAt = now
            sessionReady.value = true
            resetAuthHandled()
            notifyUserRefreshed()
            return true
        }

        /** 统一清会话：userInfo + 会话时长 + 401 去重标记，并作废在途请求 */
        function clearSessionState({resetHandled = true} = {}) {
            fetchSeq += 1
            inflight = null
            inflightSkipAuthHandler = false
            logoSeq += 1
            logoInFlight = false
            lastFetchedAt = 0
            lastLogoAt = 0
            sessionChecked = true
            lastSessionCheckAt = Date.now()
            sessionReady.value = true
            clearUserInfo()
            sessionStore().clear()
            window.dispatchEvent(new CustomEvent('auth:session-cleared'))
            if (resetHandled) resetAuthHandled()
        }

        return {
            fetchUserInfo, refreshUserInfo, bootstrapSession, beginLogin, clearSessionState,
            syncFromStorage, refreshUserLogo, sessionReady,
            username, userPic, userPicSrc, userPicThumbSrc, email, nickname, lastLogin, id,
            updateTime, createTime, categories, articlesTotal, setLastLogin,
            type, signature, allArticles, fetchArticlesCount, waitTotal, accessTotal,
            rejectTotal, fetchCategories
        }
    },
    {
        persist: {
            key: 'userInfo', // 存储的 key，默认是 store id
            storage: localStorage,
            paths: null,
            omit: ['sessionReady']
        }
    }
)
