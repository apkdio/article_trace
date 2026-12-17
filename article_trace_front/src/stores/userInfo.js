import {defineStore} from "pinia";
import {ref} from "vue";
import request from "@/utils/request.js";
import {getAllCategories} from "@/api/category.js";
import {getUserNowPicSrc} from "@/api/user.js";
import {sessionStore} from "@/stores/session.js";
import {resetAuthHandled} from "@/utils/session.js";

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

        let fetchSeq = 0
        let inflight = null
        let lastFetchedAt = 0
        let lastLogoAt = 0
        let sessionChecked = false
        let lastSessionCheckAt = 0

        function applyUserInfo(data) {
            id.value = data.id
            username.value = data.username
            nickname.value = data.nickname
            email.value = data.email
            createTime.value = data.createTime
            updateTime.value = data.updateTime
            userPic.value = data.userPic
            userPicSrc.value = data.userPicSrc
            userPicThumbSrc.value = data.userPicThumbSrc
            articlesTotal.value = data.articlesTotal
            type.value = data.type
            signature.value = data.signature ?? ""
        }

        /**
         * 拉整份用户信息：单飞去重 + 请求序号防止旧响应回写。
         * maxAge > 0 且新鲜时返回 null（复用已有 store）。
         */
        function refreshUserInfo({maxAge = 0, skipAuthHandler = false} = {}) {
            if (maxAge > 0 && lastFetchedAt && Date.now() - lastFetchedAt < maxAge) {
                return Promise.resolve(null)
            }
            if (inflight) return inflight
            const seq = ++fetchSeq
            const current = request.get("/user/userInfo", {skipAuthHandler}).then((result) => {
                if (seq !== fetchSeq) return null
                applyUserInfo(result.data)
                lastFetchedAt = Date.now()
                lastLogoAt = lastFetchedAt
                sessionChecked = true
                lastSessionCheckAt = lastFetchedAt
                return result
            }).catch((err) => {
                if (seq !== fetchSeq) return null
                throw err
            }).finally(() => {
                if (inflight === current) inflight = null
            })
            inflight = current
            return current
        }

        function fetchUserInfo() {
            // 返回 Promise 才能被 await / catch：登录、改资料等要等它写完 store 再取值
            return refreshUserInfo()
        }

        /**
         * 应用启动 / 受保护路由进入时的会话引导。
         * 未登录（401）静默清理本地缓存，不弹登录提示；网络错误保留本地缓存，下次重试。
         */
        async function bootstrapSession({maxAge = 30_000} = {}) {
            if (sessionChecked && Date.now() - lastSessionCheckAt < maxAge) {
                return Boolean(id.value)
            }
            try {
                await refreshUserInfo({skipAuthHandler: true})
                if (!id.value) return false
                resetAuthHandled()
                return true
            } catch (err) {
                if (err?.response?.status === 401) {
                    clearSessionState()
                    return false
                }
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
            const seq = fetchSeq
            const result = await getUserNowPicSrc()
            if (seq !== fetchSeq || result.code !== 0) return
            userPic.value = result.data.userPic
            userPicSrc.value = result.data.userPicSrc
            userPicThumbSrc.value = result.data.userPicThumbSrc
            lastLogoAt = Date.now()
        }

        function fetchCategories() {
            return getAllCategories().then(result => {
                categories.value = result.data.length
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

        /** 统一清会话：userInfo + 会话时长 + 401 去重标记，并作废在途请求 */
        function clearSessionState({resetHandled = true} = {}) {
            fetchSeq += 1
            inflight = null
            lastFetchedAt = 0
            lastLogoAt = 0
            sessionChecked = true
            lastSessionCheckAt = Date.now()
            clearUserInfo()
            sessionStore().clear()
            if (resetHandled) resetAuthHandled()
        }

        return {
            fetchUserInfo, refreshUserInfo, bootstrapSession, clearSessionState,
            refreshUserLogo,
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
            paths: null
        }
    }
)
