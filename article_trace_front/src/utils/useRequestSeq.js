import {onBeforeUnmount, ref} from 'vue'

/** 请求竞态守卫：只接受最新序号的响应，组件卸载时自动作废旧请求 */
export function useRequestSeq() {
    let seq = 0
    const next = () => ++seq
    const isLatest = (token) => token === seq
    const invalidate = () => {
        seq += 1
    }
    onBeforeUnmount(invalidate)
    return {next, isLatest, invalidate}
}

/**
 * 分页列表通用状态：items/total/pageNum/pageSize/loading + 竞态守卫。
 * fetcher 接收 {pageNum, pageSize}，返回后端 Result。
 */
export function usePagedList(fetcher, options = {}) {
    const {
        pageSize: initialPageSize = 10,
        clearOnBusinessError = false,
        onSuccess,
        onBusinessError,
        onError,
    } = options
    const items = ref([])
    const total = ref(0)
    const pageNum = ref(1)
    const pageSize = ref(initialPageSize)
    const loading = ref(false)
    const {next, isLatest} = useRequestSeq()

    const load = async () => {
        const token = next()
        loading.value = true
        try {
            const res = await fetcher({pageNum: pageNum.value, pageSize: pageSize.value})
            if (!isLatest(token)) return
            if (res.code === 0) {
                items.value = res.data?.items || []
                total.value = res.data?.total || 0
                onSuccess?.(res)
            } else {
                if (clearOnBusinessError) {
                    items.value = []
                    total.value = 0
                }
                onBusinessError?.(res)
            }
        } catch (err) {
            if (!isLatest(token)) return
            onError?.(err)
        } finally {
            if (isLatest(token)) loading.value = false
        }
    }

    const onSizeChange = (size) => {
        pageSize.value = size
        pageNum.value = 1
        return load()
    }
    const onCurrentChange = (num) => {
        pageNum.value = num
        return load()
    }
    const resetPage = () => {
        pageNum.value = 1
    }

    return {items, total, pageNum, pageSize, loading, load, onSizeChange, onCurrentChange, resetPage}
}
