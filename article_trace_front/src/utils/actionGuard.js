import {ref} from 'vue'

/**
 * 按钮级提交锁：同一个组件同一时间只允许一个动作在跑。
 * key 用来指明是谁在 loading（例如 `approve:12`），其余按钮只置灰。
 */
export function useActionGuard() {
    const busyKey = ref(null)
    const isBusy = (key) => busyKey.value === key
    const run = async (key, task) => {
        if (busyKey.value != null) return
        busyKey.value = key
        try {
            return await task()
        } finally {
            busyKey.value = null
        }
    }
    return {busyKey, isBusy, run}
}
