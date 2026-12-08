import {defineStore} from 'pinia'

/**
 * 会话剩余时长：由 NotificationBell 的轮询写入（unreadCount 响应里的 expiresIn），
 * 编辑器/审核面板读它显示倒计时，避免各自再开一份轮询。
 */
export const sessionStore = defineStore('session', {
    state: () => ({
        // 到期时间戳（毫秒）；0 表示未知/未登录
        expiresAt: 0
    }),
    actions: {
        setExpiresIn(seconds) {
            this.expiresAt = seconds > 0 ? Date.now() + seconds * 1000 : 0
        },
        clear() {
            this.expiresAt = 0
        }
    }
})
