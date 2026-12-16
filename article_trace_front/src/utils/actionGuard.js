import {ref} from 'vue'

/**
 * 按钮级提交锁：同一个组件同一时间只允许一个动作在跑。
 * key 用来指明是谁在 loading（例如 `approve:12`），其余按钮只置灰。
 */
export function useActionGuard() {
    const busyKey = ref(null)
    let generation = 0
    const isBusy = (key) => busyKey.value === key
    const run = async (key, task) => {
        if (busyKey.value != null) return
        const current = generation
        busyKey.value = key
        try {
            return await task()
        } finally {
            // 期间被 reset（如详情页切文章）时，不能把新一代动作的锁清掉
            if (current === generation) busyKey.value = null
        }
    }
    /** 放弃在途动作的锁（调用方自行忽略旧响应） */
    const reset = () => {
        generation += 1
        busyKey.value = null
    }
    return {busyKey, isBusy, run, reset}
}
