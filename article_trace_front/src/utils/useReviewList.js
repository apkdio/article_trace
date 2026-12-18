import {ElMessage} from 'element-plus'
import {errorText} from '@/utils/errorText.js'
import {notifyApiError} from '@/utils/requestError.js'
import {usePagedList} from '@/utils/useRequestSeq.js'

/** 审核面板列表：分页/竞态/错误提示口径统一，filter 变化时自动回到第 1 页 */
export function useReviewList(fetcher, options = {}) {
    const {
        filter,
        clearOnBusinessError = false,
        businessErrorFallback = '获取失败！',
        onSuccess,
    } = options
    const paged = usePagedList(
        ({pageNum, pageSize}) => fetcher({pageNum, pageSize, filter: filter?.value}),
        {
            clearOnBusinessError,
            onSuccess,
            onBusinessError: (res) => ElMessage.error(errorText(res.message, businessErrorFallback)),
            onError: (err) => notifyApiError(err, '数据获取失败！'),
        }
    )
    const onFilterChange = () => {
        paged.resetPage()
        paged.load()
    }
    return {...paged, onFilterChange}
}
