import {ElMessage} from 'element-plus'
import {errorText} from '@/utils/errorText.js'

/** 拦截器已经提示过的错误打上标记，调用方不再重复弹提示 */
export function markApiErrorHandled(err) {
    if (err && typeof err === 'object') err.handled = true
    return err
}

export function isApiErrorHandled(err) {
    return Boolean(err && err.handled)
}

/** 把非 0 业务结果包装成带可展示文案的 Error，避免经过 requestError 时只剩 fallback */
export function createBusinessError(message, fallback = '操作失败！') {
    const text = errorText(message, fallback)
    const err = new Error(text)
    err.businessMessage = text
    return err
}

/** 把请求异常转成一条用户提示；已由拦截器处理的 401/403/413 直接跳过 */
export function notifyApiError(err, fallback = '服务器响应失败！') {
    if (isApiErrorHandled(err)) return
    markApiErrorHandled(err)
    const timedOut = err?.code === 'ECONNABORTED' || /timeout/i.test(err?.message || '')
    const message = timedOut
        ? '请求超时，请稍后重试'
        : errorText(err?.response?.data?.message ?? err?.businessMessage, fallback)
    ElMessage.error(message)
}

/** 确认/输入弹窗链的收尾：取消提示，接口异常走统一提示，其它字符串动作忽略 */
export function handleActionError(action, fallback = '操作失败！') {
    if (action === 'cancel') {
        ElMessage.info('已取消！')
        return
    }
    if (typeof action !== 'string' && action != null) notifyApiError(action, fallback)
}
