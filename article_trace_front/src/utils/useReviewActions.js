import {ElMessage, ElMessageBox} from 'element-plus'
import {errorText} from '@/utils/errorText.js'
import {handleActionError, notifyApiError} from '@/utils/requestError.js'
import {useActionGuard} from '@/utils/actionGuard.js'

/** 审核行展示用用户名：优先昵称，缺省用登录名，再缺省用 id */
export function reviewWho(row, {nickname = 'nickname', username = 'username', id = 'userId'} = {}) {
    return row[nickname] || row[username] || ('用户#' + row[id])
}

const requiredReason = (v) => (v && v.trim().length > 0) || '拒绝理由不能为空'

/** 审核面板处置动作：统一提交锁、确认/理由输入、成功提示、刷新待办与列表 */
export function useReviewActions({load, emitHandled}) {
    const {busyKey, isBusy, run} = useActionGuard()

    const finish = async (requestFn, successMessage, failMessage) => {
        try {
            const res = await requestFn()
            if (res.code === 0) {
                ElMessage.success(successMessage)
                emitHandled?.()
                await load?.()
            } else {
                ElMessage.error(errorText(res.message, failMessage))
            }
        } catch (err) {
            notifyApiError(err, failMessage)
        }
    }

    const confirm = (key, options, requestFn) => {
        const {
            title,
            message,
            confirmButtonText = '通过',
            type = 'success',
            successMessage = '操作成功！',
            failMessage = '操作失败！',
        } = options
        return run(key, () => ElMessageBox.confirm(message, title, {
            type,
            confirmButtonText,
            cancelButtonText: '取消',
            center: true,
        }).then(() => finish(requestFn, successMessage, failMessage))
            .catch((action) => handleActionError(action)))
    }

    const prompt = (key, options, requestFn) => {
        const {
            title,
            message,
            type = '',
            placeholder,
            confirmButtonText = '提交拒绝',
            inputValidator = requiredReason,
            successMessage = '已拒绝！',
            failMessage = '操作失败！',
        } = options
        return run(key, () => ElMessageBox.prompt(message, title, {
            type,
            confirmButtonText,
            cancelButtonText: '取消',
            inputType: 'textarea',
            inputPlaceholder: placeholder,
            inputValidator,
            center: true,
        }).then(({value}) => finish(() => requestFn(value.trim()), successMessage, failMessage))
            .catch((action) => handleActionError(action)))
    }

    return {busyKey, isBusy, run, confirm, prompt}
}
