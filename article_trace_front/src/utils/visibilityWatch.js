/**
 * 页面可见性感知的轮询：页面隐藏时跳过，回到前台立即补一次；同一时间只跑一个任务。
 * 回调抛错静默，由下一次轮询重试。
 */
export function startVisibilityWatch(task, intervalMs) {
    let inFlight = false
    const tick = async () => {
        if (document.hidden || inFlight) return
        inFlight = true
        try {
            await task()
        } catch {
            // 轮询失败不提示
        } finally {
            inFlight = false
        }
    }
    const timer = setInterval(tick, intervalMs)
    const onVisibility = () => {
        if (!document.hidden) tick()
    }
    document.addEventListener('visibilitychange', onVisibility)
    return () => {
        clearInterval(timer)
        document.removeEventListener('visibilitychange', onVisibility)
    }
}
