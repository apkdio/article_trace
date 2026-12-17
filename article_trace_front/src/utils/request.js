import axios from 'axios'
import {ElMessage} from "element-plus";
import router from "@/router/index.js";
import {userInfoStore} from "@/stores/userInfo.js";
import {isAuthHandled, markAuthHandled} from "@/utils/session.js";
import {errorText} from "@/utils/errorText.js";
import {markApiErrorHandled} from "@/utils/requestError.js";

const baseUrl = '/api'
// withCredentials：令牌在 HttpOnly Cookie 里，要允许跨端口/跨域调试时也带上它。
// 同源请求本来就带 Cookie，这里显式写出来是为了避免以后改代理配置时踩坑。
// timeout：弱网下不能让请求永远挂着，15 秒后按超时统一提示。
const instance = axios.create({baseURL: baseUrl, withCredentials: true, timeout: 15000})

// 相同 403 消息短时间内只弹一次，避免页面并发请求各弹一条
let lastForbiddenMessage = ''
let lastForbiddenAt = 0
const FORBIDDEN_TOAST_INTERVAL = 3000

// 故意没有请求拦截器：令牌由浏览器自动附带，前端拿不到也不该拿。
// 以前往 Authorization 头里塞 token，等于把凭证暴露给同源 JS，XSS 一打就丢。

// 响应拦截器
instance.interceptors.response.use(
    result => {
        return result.data
    },
    err => {
        // 检查 err.response 是否存在
        if (err.response) {
            // 会话引导等探测请求自行处理 401，不弹全局提示、不跳登录
            if (err.config?.skipAuthHandler) {
                return Promise.reject(err)
            }
            // 413：请求体超过 nginx / Spring 的上限。默认只会提示「网络错误」，
            // 用户猜不到是内容太大——长文里粘了图片（编辑器会转成 base64）时最容易踩到。
            if (err.response.status === 413) {
                ElMessage.error("内容过大，未能保存。请删掉一些内嵌图片，或把图片改用封面 / 外链。")
                return Promise.reject(markApiErrorHandled(err))
            }
            // 401：未登录 / 会话过期。message.expired 区分文案，两种都要清会话并回登录页
            if (err.response.status === 401) {
                if (!isAuthHandled()) {
                    markAuthHandled()
                    const msg = err.response.data?.message
                    const expired = msg && typeof msg === 'object' && msg.expired === true
                    ElMessage.warning(expired ? "登录已过期，请重新登录" : "请先登录")
                    userInfoStore().clearSessionState({resetHandled: false})
                    // 编辑器等页面收到后先把未提交内容落草稿，登录完回来还能恢复
                    window.dispatchEvent(new CustomEvent('auth:expired'))
                    const current = router.currentRoute.value
                    // 公开页（门户 / 文章详情）过期只清状态与提示，别把正在看文章的人拽去登录页；
                    // 要登录的页才去登录页，并带上回跳
                    if (current.meta?.roles && current.name !== 'Login') {
                        router.push({name: 'Login', query: {redirect: current.fullPath}})
                    }
                }
                return Promise.reject(markApiErrorHandled(err))
            }
            // 403：身份有效但角色不允许，只提示，不登出、不清草稿
            if (err.response.status === 403) {
                const message = errorText(err.response.data?.message, "无权访问！")
                const now = Date.now()
                if (message !== lastForbiddenMessage || now - lastForbiddenAt > FORBIDDEN_TOAST_INTERVAL) {
                    ElMessage.error(message)
                    lastForbiddenMessage = message
                    lastForbiddenAt = now
                }
                return Promise.reject(markApiErrorHandled(err))
            }
        }
        return Promise.reject(err)
    }
)

export default instance
