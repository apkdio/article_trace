<script setup>
import {nextTick, ref} from 'vue'
import {ChatDotRound, Clock, Close, Delete, Plus} from '@element-plus/icons-vue'
import {askAgentStream, deleteSession, getAgentHealth, getSessionMessages, isAgentHealthUsable, listSessions} from "@/api/agent.js";
import {errorText} from "@/utils/errorText.js";
import {notifyApiError} from "@/utils/requestError.js";

const open = ref(false)
const input = ref('')
const streaming = ref(false)
const messages = ref([])
const streamingContent = ref('')
const matchedArticles = ref([])
const chatBoxRef = ref(null)

// 多会话管理
const sessionId = ref('')
const sessions = ref([])
const showHistory = ref(false)
const loadingHistory = ref(false)

// agent 可用性：null=探测中，false=未启用（窗口照常渲染，仅内容区提示）
// enabled 是 Java 侧总开关，ok 由 agent 上报（问答依赖的 LLM 不可用时为 false）；
// 只看 enabled 会让「搜索能用、问答没模型」的部署上问答入口亮着却一点就报错
const agentEnabled = ref(null)
let healthPromise = null

// 首次展开聊天窗时探测；不可用/失败不缓存，下次展开继续重试
function ensureAgentHealth() {
    if (healthPromise || agentEnabled.value === true) return healthPromise
    agentEnabled.value = null
    healthPromise = getAgentHealth()
        .then((res) => {
            agentEnabled.value = isAgentHealthUsable(res)
        })
        .catch(() => {
            agentEnabled.value = false
        })
        .finally(() => {
            healthPromise = null
        })
    return healthPromise
}

function toggle() {
    open.value = !open.value
    if (open.value) {
        showHistory.value = false
        scrollToBottom()
        ensureAgentHealth()
    }
}

async function send() {
    const query = input.value.trim()
    if (!query || streaming.value || agentEnabled.value !== true) return
    showHistory.value = false

    messages.value.push({role: 'user', content: query})
    input.value = ''
    streaming.value = true
    streamingContent.value = ''
    matchedArticles.value = []
    scrollToBottom()

    let failed = false
    let failText = ''
    try {
        await askAgentStream(
            {query, sessionId: sessionId.value || undefined},
            {
                onSession: (sid) => {
                    if (sid) sessionId.value = sid
                },
                onArticles: (list) => {
                    matchedArticles.value = list || []
                },
                onDelta: (text) => {
                    streamingContent.value += text
                    scrollToBottom()
                },
                onError: (msg) => {
                    // 流中失败（如答案引用了不存在的来源，agent 末条回 ok=False）不能静默忽略：
                    // 之前已经把内容逐字下发过来了，那一段是「不可信」的，必须整条丢弃
                    failed = true
                    failText = msg || 'AI 助手暂时不可用。'
                }
            }
        )
        messages.value.push(failed
            ? {role: 'assistant', content: failText, failed: true}
            : {role: 'assistant', content: streamingContent.value, articles: matchedArticles.value})
    } catch (e) {
        ElMessage.error('对话失败，请稍后重试')
        // 连接断了也一样：已经下发的半截答案不能当正常回答留下
        messages.value.push({role: 'assistant', content: '抱歉，AI 助手暂时不可用。', failed: true})
    } finally {
        streaming.value = false
        streamingContent.value = ''
        matchedArticles.value = []
        scrollToBottom()
    }
}

function newSession() {
    if (streaming.value) return
    sessionId.value = ''
    messages.value = []
    streamingContent.value = ''
    matchedArticles.value = []
    showHistory.value = false
}

function toggleHistory() {
    if (showHistory.value) {
        showHistory.value = false
        return
    }
    showHistory.value = true
    loadSessions()
}

async function loadSessions() {
    loadingHistory.value = true
    try {
        const res = await listSessions()
        if (res.code === 0) {
            sessions.value = res.data || []
        } else {
            ElMessage.error(errorText(res.message, '加载会话列表失败'))
        }
    } catch (e) {
        notifyApiError(e, '加载会话列表失败')
    } finally {
        loadingHistory.value = false
    }
}

async function switchSession(session) {
    if (streaming.value) return
    sessionId.value = session.sessionId
    showHistory.value = false
    messages.value = []
    try {
        const res = await getSessionMessages(session.sessionId)
        if (res.code === 0) {
            messages.value = (res.data || []).map(m => ({role: m.role, content: m.content}))
        } else {
            ElMessage.error(errorText(res.message, '加载会话记录失败'))
        }
    } catch (e) {
        notifyApiError(e, '加载会话记录失败')
    }
    scrollToBottom()
}

async function removeSession(session) {
    if (streaming.value) return
    try {
        const res = await deleteSession(session.sessionId)
        if (res.code !== 0) {
            ElMessage.error(errorText(res.message, '删除会话失败'))
            return
        }
        sessions.value = sessions.value.filter(s => s.sessionId !== session.sessionId)
        if (sessionId.value === session.sessionId) {
            sessionId.value = ''
            messages.value = []
        }
        ElMessage.success('已删除会话')
    } catch (e) {
        notifyApiError(e, '删除会话失败')
    }
}

function goArticle(id) {
    window.open(`/article/${id}`, '_blank')
}

function scrollToBottom() {
    nextTick(() => {
        if (chatBoxRef.value) {
            chatBoxRef.value.scrollTop = chatBoxRef.value.scrollHeight
        }
    })
}

/** 会话列表的时间展示：今天显示 HH:mm，否则显示 MM-DD */
function formatSessionTime(ts) {
    if (!ts) return ''
    const d = new Date(ts)
    if (isNaN(d.getTime())) return ''
    const hh = String(d.getHours()).padStart(2, '0')
    const mm = String(d.getMinutes()).padStart(2, '0')
    if (d.toDateString() === new Date().toDateString()) {
        return `${hh}:${mm}`
    }
    const M = String(d.getMonth() + 1).padStart(2, '0')
    const D = String(d.getDate()).padStart(2, '0')
    return `${M}-${D}`
}
</script>

<template>
    <div class="agent-chat">
        <!-- 悬浮按钮 -->
        <button class="chat-fab" type="button" @click="toggle">
            <el-icon v-if="!open" :size="24">
                <ChatDotRound/>
            </el-icon>
            <el-icon v-else :size="24">
                <Close/>
            </el-icon>
        </button>

        <!-- 聊天面板 -->
        <transition name="chat-panel">
            <div v-if="open" class="chat-panel">
                <div class="chat-header">
                    <div class="header-text">
                        <span class="chat-title">文迹 AI 助手</span>
                        <span class="chat-subtitle">基于站内文章的知识问答</span>
                    </div>
                    <div v-if="agentEnabled === true" class="header-actions">
                        <el-tooltip content="新建会话" placement="bottom">
                            <el-icon class="action-btn" @click="newSession">
                                <Plus/>
                            </el-icon>
                        </el-tooltip>
                        <el-tooltip content="历史会话" placement="bottom">
                            <el-icon class="action-btn" @click="toggleHistory">
                                <Clock/>
                            </el-icon>
                        </el-tooltip>
                    </div>
                </div>

                <!-- 未启用：窗口照常渲染，仅内容区提示 -->
                <div v-if="agentEnabled === false" class="chat-disabled">
                    <el-icon :size="40">
                        <ChatDotRound/>
                    </el-icon>
                    <p>暂未启用 AI 功能</p>
                </div>

                <!-- 首次探测中：先别放行输入，避免健康接口还没回来就发 /agent/ask -->
                <div v-else-if="agentEnabled === null" class="chat-disabled">
                    <el-icon :size="40">
                        <ChatDotRound/>
                    </el-icon>
                    <p>正在检测 AI 功能...</p>
                </div>

                <!-- 历史会话列表 -->
                <div v-else-if="showHistory" class="session-list">
                    <div v-if="loadingHistory" class="session-tip">加载中...</div>
                    <div v-else-if="sessions.length === 0" class="session-tip">暂无历史会话</div>
                    <div v-for="s in sessions" v-else :key="s.sessionId"
                         :class="['session-item', {active: s.sessionId === sessionId}]"
                         @click="switchSession(s)">
                        <div class="session-main">
                            <div class="session-title">{{ s.title || '（空会话）' }}</div>
                            <div class="session-meta">{{ s.messageCount }} 条 · {{ formatSessionTime(s.updatedAt) }}</div>
                        </div>
                        <el-icon class="session-del" @click.stop="removeSession(s)">
                            <Delete/>
                        </el-icon>
                    </div>
                </div>

                <!-- 消息区 -->
                <div v-else class="chat-messages" ref="chatBoxRef">
                    <div v-if="messages.length === 0 && !streaming" class="chat-empty">
                        <el-icon :size="40">
                            <ChatDotRound/>
                        </el-icon>
                        <p>你好，我是文迹 AI 助手</p>
                        <p class="empty-tip">可以问我「有什么关于 xxx 的文章」</p>
                    </div>

                    <div v-for="(msg, index) in messages" :key="index" :class="['msg', msg.role, {failed: msg.failed}]">
                        <div class="bubble">{{ msg.content }}</div>
                        <div v-if="msg.articles && msg.articles.length" class="refs">
                            <div v-for="a in msg.articles" :key="a.id" class="ref-item"
                                 @click="goArticle(a.id)">
                                <span class="ref-title">{{ a.title }}</span>
                            </div>
                        </div>
                    </div>

                    <!-- 流式输出中的答案 -->
                    <div v-if="streaming" class="msg assistant">
                        <div class="bubble">{{ streamingContent }}<span class="cursor">▍</span></div>
                    </div>
                </div>

                <div v-if="agentEnabled === true && !showHistory" class="chat-input">
                    <el-input
                        v-model="input"
                        placeholder="问我关于文章的问题..."
                        :disabled="streaming"
                        @keyup.enter="send"
                    />
                    <el-button type="primary" :loading="streaming" @click="send">发送</el-button>
                </div>
            </div>
        </transition>
    </div>
</template>

<style lang="scss" scoped>
.agent-chat {
    /* 浮层高于页面局部遮罩（.el-loading-mask 已压到 5），低于对话框 / 抽屉（2000+） */
    position: fixed;
    right: 24px;
    bottom: 24px;
    z-index: 1000;

    .chat-fab {
        position: absolute;
        right: 0;
        bottom: 0;
        width: 56px;
        height: 56px;
        border-radius: 50%;
        border: none;
        background: var(--at-banner-master);
        color: #fff;
        cursor: pointer;
        box-shadow: var(--at-shadow-dropdown);
        display: flex;
        align-items: center;
        justify-content: center;
        transition: transform 0.2s;

        &:hover {
            transform: scale(1.08);
        }
    }

    .chat-panel {
        position: absolute;
        right: 0;
        bottom: 68px;
        width: 360px;
        height: 500px;
        background: var(--at-bg-card);
        border: 1px solid var(--at-border-warm);
        border-radius: 16px;
        box-shadow: var(--at-shadow-dropdown);
        display: flex;
        flex-direction: column;
        overflow: hidden;

        .chat-header {
            background: var(--at-banner-master);
            color: #fff;
            padding: 14px 16px;
            display: flex;
            align-items: center;
            justify-content: space-between;

            .header-text {
                display: flex;
                flex-direction: column;
                gap: 2px;
            }

            .chat-title {
                font-size: 16px;
                font-weight: 600;
            }

            .chat-subtitle {
                font-size: 12px;
                opacity: 0.85;
            }

            .header-actions {
                display: flex;
                gap: 12px;

                .action-btn {
                    font-size: 18px;
                    cursor: pointer;
                    opacity: 0.9;
                    transition: opacity 0.2s;

                    &:hover {
                        opacity: 1;
                    }
                }
            }
        }

        .chat-disabled {
            flex: 1;
            display: flex;
            flex-direction: column;
            align-items: center;
            justify-content: center;
            gap: 10px;
            background: var(--at-bg-stat);
            color: var(--at-text-secondary);

            p {
                margin: 0;
                font-size: 14px;
                color: var(--at-text-regular);
            }
        }

        .session-list {
            flex: 1;
            overflow-y: auto;
            background: var(--at-bg-stat);
            padding: 8px;

            .session-tip {
                margin: 40px auto 0;
                text-align: center;
                font-size: 13px;
                color: var(--at-text-secondary);
            }

            .session-item {
                display: flex;
                align-items: center;
                justify-content: space-between;
                gap: 8px;
                padding: 10px 12px;
                border-radius: 8px;
                cursor: pointer;
                transition: background 0.2s;

                &:hover {
                    background: var(--at-row-hover);

                    .session-del {
                        color: var(--at-text-secondary);
                    }
                }

                &.active {
                    background: var(--at-celadon-tag-bg);
                }

                .session-main {
                    flex: 1;
                    min-width: 0;
                }

                .session-title {
                    font-size: 13px;
                    color: var(--at-text-main);
                    overflow: hidden;
                    text-overflow: ellipsis;
                    white-space: nowrap;
                }

                .session-meta {
                    margin-top: 2px;
                    font-size: 11px;
                    color: var(--at-text-secondary);
                }

                .session-del {
                    flex-shrink: 0;
                    font-size: 15px;
                    color: transparent;
                    transition: color 0.2s;

                    &:hover {
                        color: var(--el-color-danger);
                    }
                }
            }
        }

        .chat-messages {
            flex: 1;
            overflow-y: auto;
            padding: 16px;
            background: var(--at-bg-stat);
            display: flex;
            flex-direction: column;
            gap: 12px;

            .chat-empty {
                margin: auto;
                text-align: center;
                color: var(--at-text-secondary);

                p {
                    margin: 8px 0 0;
                    font-size: 14px;
                    color: var(--at-text-regular);
                }

                .empty-tip {
                    font-size: 12px;
                    color: var(--at-text-secondary);
                }
            }

            .msg {
                display: flex;
                flex-direction: column;
                max-width: 85%;

                &.user {
                    align-self: flex-end;

                    .bubble {
                        background: var(--at-celadon);
                        color: var(--at-text-inverse);
                        border-radius: 12px 12px 4px 12px;
                    }
                }

                &.assistant {
                    align-self: flex-start;

                    .bubble {
                        background: var(--at-bg-card);
                        color: var(--at-text-main);
                        border-radius: 12px 12px 12px 4px;
                        box-shadow: 0 1px 4px rgba(44, 42, 38, 0.06);
                    }
                }

                /* 流中失败/生成失败：这不是一条正常回答，用弱化色区分出来 */
                &.failed .bubble {
                    color: var(--at-text-secondary);
                    font-style: italic;
                    background: rgba(180, 85, 45, 0.08);
                }

                .bubble {
                    padding: 10px 14px;
                    font-size: 14px;
                    line-height: 1.6;
                    word-break: break-word;
                    white-space: pre-wrap;
                }

                .cursor {
                    animation: blink 1s step-end infinite;
                }

                .refs {
                    margin-top: 6px;
                    display: flex;
                    flex-direction: column;
                    gap: 6px;

                    .ref-item {
                        background: var(--at-bg-card);
                        border-left: 3px solid var(--at-celadon);
                        border-radius: 6px;
                        padding: 6px 10px;
                        font-size: 12px;
                        color: var(--at-celadon-dark);
                        cursor: pointer;
                        box-shadow: 0 1px 4px rgba(44, 42, 38, 0.06);
                        overflow: hidden;
                        text-overflow: ellipsis;
                        white-space: nowrap;

                        &:hover {
                            background: var(--at-celadon-tag-bg);
                        }
                    }
                }
            }
        }

        .chat-input {
            display: flex;
            gap: 8px;
            padding: 12px 16px;
            border-top: 1px solid var(--at-border-warm);
            background: var(--at-bg-card);
        }
    }
}

@keyframes blink {
    0%, 100% {
        opacity: 1;
    }
    50% {
        opacity: 0;
    }
}

.chat-panel-enter-active,
.chat-panel-leave-active {
    transition: all 0.25s ease;
}

.chat-panel-enter-from,
.chat-panel-leave-to {
    opacity: 0;
    transform: translateY(16px) scale(0.96);
}
</style>
