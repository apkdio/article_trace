<script setup>
/**
 * 站内通知铃铛 + 抽屉，后台与门户两处布局共用（避免轮询逻辑复制两份后不一致）。
 * 铃铛外观由父组件通过作用域插槽（open / unread）决定，不传则用默认图标样式。
 */
import {ref, onMounted, onUnmounted} from 'vue'
import {Bell} from '@element-plus/icons-vue'
import {errorText} from '@/utils/errorText.js'
import {notifyApiError} from '@/utils/requestError.js'
import {startVisibilityWatch} from '@/utils/visibilityWatch.js'
import {usePagedList} from '@/utils/useRequestSeq.js'
import AppPagination from '@/components/AppPagination.vue'
import {sessionStore} from '@/stores/session.js'
import {userInfoStore} from '@/stores/userInfo.js'
import {
    deleteNotification,
    listNotifications,
    markAllRead,
    markRead as markReadApi,
    unreadCount
} from "@/api/notification.js";

// 模板有铃铛 + 抽屉两个根节点，显式把父级 class/事件透传到铃铛根，避免拆分后样式/提示失效
defineOptions({inheritAttrs: false})

const notifyDrawer = ref(false)
const unread = ref(0)
// 类型筛选：all / system / audit / report
const notifyType = ref('all')
const {
    items: notifyList,
    total: notifyTotal,
    pageNum: notifyPage,
    pageSize: notifyPageSize,
    loading: notifyLoading,
    load: loadNotify,
    onCurrentChange: onNotifyPageChange,
} = usePagedList(
    ({pageNum, pageSize}) => listNotifications(notifyType.value, pageNum, pageSize),
    {onError: (e) => notifyApiError(e, '加载通知失败！')}
)

// 实时提醒：定时轮询未读数，出现新增时轻提示（首次加载不提示）
const POLL_INTERVAL_MS = 60 * 1000
let stopPoll = null
let unreadInflight = null
let unreadInitialized = false
// 10 分钟内的到期提示只弹一次；剩余时长回升（重新登录）后允许再提示
let expiryWarned = false

const fetchUnread = async ({notifyOnIncrease = false} = {}) => {
    try {
        const res = await unreadCount()
        if (res.code !== 0) return
        const payload = res.data
        const next = typeof payload === 'number' ? payload : (payload?.count ?? 0)
        const expiresIn = payload && typeof payload === 'object' ? payload.expiresIn : null
        // 同步给编辑器 / 审核面板的剩余时间提示，避免它们各自再轮询一遍
        sessionStore().setExpiresIn(expiresIn || 0)
        if (expiresIn > 0 && expiresIn <= 600 && !expiryWarned) {
            expiryWarned = true
            ElMessage.warning({
                message: '登录将在 10 分钟内过期，请保存工作后重新登录',
                duration: 8000
            })
        } else if (expiresIn > 600) {
            expiryWarned = false
        }
        if (notifyOnIncrease && unreadInitialized && next > unread.value) {
            // 新通知可能来自审核结果：顺带刷新用户信息（昵称/头像/角色）并通知待审状态页更新
            userInfoStore().refreshUserInfo({maxAge: 5_000}).catch(() => {})
            ElMessage({
                message: `你有 ${next - unread.value} 条新的站内通知`,
                type: 'info',
                duration: 4000
            })
        }
        unreadInitialized = true
        unread.value = next
    } catch (e) {
        // 未读数获取失败不影响主流程
    }
}

// 轮询与手动刷新共用单飞，避免慢请求重叠
const loadUnread = (options = {}) => {
    if (!userInfoStore().id) return Promise.resolve()
    if (unreadInflight) return unreadInflight
    const current = fetchUnread(options).finally(() => {
        if (unreadInflight === current) unreadInflight = null
    })
    unreadInflight = current
    return current
}

const openNotify = () => {
    notifyDrawer.value = true
    notifyPage.value = 1
    loadNotify()
    // 打开抽屉时同步一次未读数，避免角标与列表不一致
    loadUnread()
}

const switchType = () => {
    notifyPage.value = 1
    loadNotify()
}

const removeNotify = async (item) => {
    try {
        const res = await deleteNotification(item.id)
        if (res.code !== 0) {
            ElMessage.error(errorText(res.message, '删除失败！'))
            return
        }
        if (item.isRead === 0) unread.value = Math.max(0, unread.value - 1)
        // 删掉当前页最后一条时回退一页，避免停在空页
        if (notifyList.value.length === 1 && notifyPage.value > 1) {
            notifyPage.value -= 1
        }
        await loadNotify()
    } catch (e) {
        notifyApiError(e, '删除失败！')
    }
}

const readOne = async (item) => {
    if (item.isRead === 1) return
    try {
        const res = await markReadApi(item.id)
        if (res.code === 0) {
            item.isRead = 1
            unread.value = Math.max(0, unread.value - 1)
        }
    } catch (e) {
        // 忽略
    }
}

const readAll = async () => {
    try {
        const res = await markAllRead()
        if (res.code === 0) {
            notifyList.value.forEach(i => i.isRead = 1)
            unread.value = 0
            ElMessage.success('已全部标记为已读')
        }
    } catch (e) {
        notifyApiError(e, '操作失败！')
    }
}

const stopPolling = () => {
    if (stopPoll) {
        stopPoll()
        stopPoll = null
    }
}

onMounted(() => {
    loadUnread()
    stopPoll = startVisibilityWatch(() => loadUnread({notifyOnIncrease: true}), POLL_INTERVAL_MS)
    window.addEventListener('auth:expired', stopPolling)
})

onUnmounted(() => {
    stopPolling()
    unreadInflight = null
    window.removeEventListener('auth:expired', stopPolling)
})

defineExpose({openNotify, unread})
</script>

<template>
    <span v-bind="$attrs" class="notification-bell-root">
        <el-badge :value="unread" :max="99" :hidden="unread === 0" class="notify-badge">
            <slot :open="openNotify" :unread="unread">
                <el-icon class="notify-bell" :size="20" @click="openNotify">
                    <Bell/>
                </el-icon>
            </slot>
        </el-badge>

    <el-drawer v-model="notifyDrawer" title="站内通知" size="380px" class="notify-drawer" append-to-body>
        <div class="notify-toolbar">
            <el-radio-group v-model="notifyType" size="small" @change="switchType">
                <el-radio-button value="all">全部</el-radio-button>
                <el-radio-button value="system">系统</el-radio-button>
                <el-radio-button value="audit">审核</el-radio-button>
                <el-radio-button value="report">举报</el-radio-button>
            </el-radio-group>
            <el-button size="small" text type="primary" :disabled="unread === 0" @click="readAll">
                全部已读
            </el-button>
        </div>
        <div v-loading="notifyLoading" class="notify-list">
            <div v-if="!notifyLoading && notifyList.length === 0" class="notify-empty">暂无通知</div>
            <div v-for="item in notifyList" :key="item.id"
                 :class="['notify-item', {unread: item.isRead === 0}]"
                 @click="readOne(item)">
                <div class="notify-title">
                    <span v-if="item.isRead === 0" class="notify-dot"></span>{{ item.title }}
                </div>
                <div class="notify-content">{{ item.content }}</div>
                <div class="notify-time">
                    <span>{{ item.createTime }}</span>
                    <el-button size="small" text type="danger" @click.stop="removeNotify(item)">
                        删除
                    </el-button>
                </div>
            </div>
        </div>
        <div v-if="notifyTotal > notifyPageSize" class="notify-pager">
            <AppPagination
                v-model:current-page="notifyPage"
                :page-size="notifyPageSize"
                :total="notifyTotal"
                layout="prev, pager, next"
                small
                @current-change="onNotifyPageChange"
            />
        </div>
    </el-drawer>
    </span>
</template>

<style lang="scss" scoped>
.notification-bell-root {
    display: inline-flex;
    align-items: center;
}

/* 注意：这里不给 .notify-badge 加外边距——间距由各页面按自己的布局决定 */
.notify-badge {
    cursor: pointer;

    .notify-bell {
        color: var(--at-text-regular);
        transition: color 0.2s;
        display: block;

        &:hover {
            color: var(--at-celadon);
        }
    }
}
</style>

<!-- 抽屉内容会 teleport 到 body，scoped 样式无法命中，故用独立 class 限定 -->
<style lang="scss">
.notify-drawer {
    .notify-toolbar {
        display: flex;
        align-items: center;
        justify-content: space-between;
        margin-bottom: 8px;
    }

    .notify-list {
        position: relative;
        min-height: 120px;
    }

    .notify-empty {
        padding: 40px 0;
        text-align: center;
        font-size: 13px;
        color: var(--at-text-secondary);
    }

    .notify-item {
        padding: 10px 12px;
        border-radius: 8px;
        border-bottom: 1px solid var(--at-divider-warm);
        cursor: pointer;
        transition: background 0.2s;

        &:hover {
            background: var(--at-bg-tint);
        }

        &.unread .notify-title {
            font-weight: 600;
        }

        .notify-title {
            display: flex;
            align-items: center;
            gap: 6px;
            font-size: 14px;
            color: var(--at-text-main);
        }

        .notify-dot {
            flex-shrink: 0;
            width: 6px;
            height: 6px;
            border-radius: 50%;
            background: var(--el-color-danger);
        }

        .notify-content {
            margin-top: 4px;
            font-size: 13px;
            line-height: 1.5;
            color: var(--at-text-regular);
            word-break: break-word;
        }

        .notify-time {
            display: flex;
            align-items: center;
            justify-content: space-between;
            margin-top: 4px;
            font-size: 12px;
            color: var(--at-text-secondary);
        }
    }

    .notify-pager {
        display: flex;
        justify-content: center;
        margin-top: 12px;
    }
}
</style>
