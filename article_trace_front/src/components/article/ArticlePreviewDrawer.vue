<script setup>
import {computed, nextTick, ref, watch} from 'vue'
import {Calendar, DArrowLeft, DArrowRight, User} from '@element-plus/icons-vue'
import {renderMathIn} from '@/utils/mathRender.js'
import {articleStateLabel, articleStateTagType} from '@/constants/articleState.js'

const visible = defineModel('visible', {type: Boolean, default: false})
const collapsed = defineModel('collapsed', {type: Boolean, default: false})
const props = defineProps({
    historyMode: {type: Boolean, default: false},
    loading: {type: Boolean, default: false},
    data: {type: Object, default: () => ({})},
    historyItems: {type: Array, default: () => []},
    historyVersion: {type: [Number, String], default: null},
})
const emit = defineEmits(['select-version'])

const previewContentRef = ref()
const reversedHistoryItems = computed(() => [...props.historyItems].reverse())

const renderPreviewMath = async () => {
    await nextTick()
    if (visible.value) renderMathIn(previewContentRef.value)
}
watch(() => [visible.value, props.data.content], renderPreviewMath)

// 仅当标题实际溢出时才触发平滑滚动，避免短标题悬停晃动
const onHistoryNodeEnter = (e) => {
    const box = e.currentTarget?.querySelector('.history-node-title')
    const text = box?.querySelector('.history-node-title-text')
    if (!box || !text) return
    const overflow = text.scrollWidth - box.clientWidth
    if (overflow > 2) {
        const duration = Math.max(2.2, overflow / 36)
        box.classList.add('is-scrolling')
        text.style.setProperty('--scroll-dist', `${overflow}px`)
        text.style.setProperty('--scroll-duration', `${duration.toFixed(2)}s`)
    }
}

const onHistoryNodeLeave = (e) => {
    const box = e.currentTarget?.querySelector('.history-node-title')
    const text = box?.querySelector('.history-node-title-text')
    if (!box || !text) return
    box.classList.remove('is-scrolling')
    text.style.removeProperty('--scroll-dist')
    text.style.removeProperty('--scroll-duration')
}
</script>

<template>
    <el-drawer
        v-model="visible"
        :title="historyMode ? '历史版本' : '文章预览'"
        direction="rtl"
        :size="historyMode ? '68%' : '55%'"
        :class="['article-drawer', { 'is-history-drawer': historyMode }]"
        append-to-body
        custom-class="modern-preview-drawer"
    >
        <div v-loading="historyMode && loading" :class="historyMode ? 'history-layout' : 'preview-wrapper'">
            <div :class="historyMode ? 'history-reader' : 'preview-reader'">
                <div class="preview-container">
                    <h1 class="article-title">{{ data.title }}</h1>

                    <div class="article-meta">
                        <div class="meta-left">
                            <span class="meta-item author">
                                <el-icon><User/></el-icon> {{ data.createUserName }}
                            </span>
                            <span class="meta-item time">
                                <el-icon><Calendar/></el-icon> {{ data.createTime }}
                            </span>
                        </div>
                        <div class="meta-right">
                            <el-tag size="small" effect="plain" round>{{ data.categoryName }}</el-tag>
                            <el-tag :type="articleStateTagType(data.state)" size="small" round effect="dark">{{ articleStateLabel(data.state) }}</el-tag>
                        </div>
                    </div>

                    <el-alert
                        v-if="data.sensitiveHit === 1"
                        type="error"
                        :closable="false"
                        show-icon
                        class="sensitive-alert"
                        title="命中违禁词：已取消直接发布，转入待审核并排在最前"
                    >
                        <template #default>命中的词：{{ data.sensitiveWords || '（未记录）' }}</template>
                    </el-alert>

                    <el-divider/>
                    <div ref="previewContentRef" class="article-content article-body" v-html="data.content"></div>
                </div>
            </div>

            <!-- 时光机：右侧可折叠 Git 风格纵向时间线（只列已发布过的版本） -->
            <aside v-if="historyMode" class="history-sidebar" :class="{ 'is-collapsed': collapsed }">
                <div class="history-sidebar-header">
                    <template v-if="!collapsed">
                        <div class="history-sidebar-title">
                            <span>版本轨迹</span>
                            <span class="history-count-badge">{{ historyItems.length }}</span>
                        </div>
                        <el-tooltip content="收起" placement="left" :enterable="false">
                            <el-button text size="small" class="history-collapse-btn" :icon="DArrowRight"
                                       @click="collapsed = true"/>
                        </el-tooltip>
                    </template>
                    <template v-else>
                        <el-tooltip content="展开" placement="left" :enterable="false">
                            <el-button text size="small" class="history-collapse-btn" :icon="DArrowLeft"
                                       @click="collapsed = false"/>
                        </el-tooltip>
                    </template>
                </div>

                <div v-if="collapsed" class="history-collapsed-strip" @click="collapsed = false">
                    <span class="history-collapsed-label">时光机 - Version {{ historyVersion ?? '-' }}</span>
                </div>

                <div v-else class="history-timeline">
                    <div
                        v-for="item in reversedHistoryItems"
                        :key="item.contentVersion"
                        class="history-node"
                        :class="{ 'is-active': item.contentVersion === historyVersion, 'is-current': item.current }"
                        @click="emit('select-version', item.contentVersion)"
                        @mouseenter="onHistoryNodeEnter"
                        @mouseleave="onHistoryNodeLeave"
                    >
                        <div class="history-rail" aria-hidden="true">
                            <span class="history-line history-line-top"></span>
                            <span class="history-dot"></span>
                            <span class="history-line history-line-bottom"></span>
                        </div>
                        <div class="history-card">
                            <div v-if="item.current" class="history-node-head">
                                <el-tag size="small" type="success" effect="plain">当前</el-tag>
                            </div>
                            <div class="history-node-title">
                                <span class="history-node-title-text">{{ item.title || '（无标题）' }}</span>
                            </div>
                            <div class="history-node-time">{{ item.savedAt || '—' }}</div>
                        </div>
                    </div>
                </div>
            </aside>
        </div>

        <!-- 历史只读：不提供恢复入口，避免借历史改变线上内容 -->
        <template v-if="historyMode" #footer>
            <div class="history-footer">
                <span class="history-hint">历史版本仅供查看</span>
            </div>
        </template>
    </el-drawer>
</template>

<style lang="scss" scoped>
.history-footer {
    display: flex;
    align-items: center;
    gap: 12px;
    justify-content: flex-end;

    .history-hint {
        margin-right: auto;
        font-size: 12px;
        color: var(--at-text-secondary);
    }
}

.history-layout {
    display: flex;
    width: 100%;
    height: 100%;
    min-height: 0;
}

.history-sidebar {
    width: 248px;
    flex-shrink: 0;
    display: flex;
    flex-direction: column;
    border-left: 1px solid var(--at-border-warm);
    background: transparent;
    transition: width 0.24s cubic-bezier(0.22, 1, 0.36, 1);

    &.is-collapsed {
        width: 44px;

        .history-sidebar-header {
            justify-content: center;
            padding: 0;
        }
    }
}

.history-sidebar-header {
    height: 46px;
    padding: 0 10px 0 14px;
    display: flex;
    align-items: center;
    justify-content: space-between;
    border-bottom: 1px solid var(--at-divider-warm);
    flex-shrink: 0;
}

.history-sidebar-title {
    display: flex;
    align-items: center;
    gap: 6px;
    font-size: 13px;
    font-weight: 600;
    color: var(--at-text-main);
    white-space: nowrap;
}

.history-count-badge {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 20px;
    height: 18px;
    padding: 0 6px;
    border-radius: 999px;
    font-size: 11px;
    font-weight: 600;
    background: var(--at-celadon-tag-bg);
    color: var(--at-celadon);
}

.history-collapse-btn {
    color: var(--at-text-secondary);
    padding: 4px;

    &:hover {
        color: var(--at-celadon);
        background: var(--at-bg-tint);
    }
}

.history-collapsed-strip {
    flex: 1;
    display: flex;
    align-items: flex-start;
    justify-content: center;
    padding-top: 18px;
    cursor: pointer;
    color: var(--at-text-secondary);
    transition: background-color 0.2s, color 0.2s;

    &:hover {
        background: var(--at-bg-tint);
        color: var(--at-celadon);
    }
}

.history-collapsed-label {
    writing-mode: vertical-rl;
    letter-spacing: 2px;
    font-size: 13px;
    font-weight: 500;
    user-select: none;
}

.history-timeline {
    flex: 1;
    overflow-y: auto;
    padding: 14px 10px 18px 8px;
}

.history-node {
    display: flex;
    align-items: stretch;
    cursor: pointer;

    &:first-child .history-line-top {
        opacity: 0;
    }

    &:last-child .history-line-bottom {
        opacity: 0;
    }

    &:hover .history-card {
        background: var(--at-bg-tint);
        border-color: var(--at-divider-warm);
    }

    &.is-current .history-dot {
        border-color: var(--at-celadon);
    }

    &.is-active {
        .history-dot {
            background: var(--at-celadon);
            border-color: var(--at-celadon);
            box-shadow: 0 0 0 4px var(--at-celadon-tag-bg);
            transform: scale(1.1);
        }

        .history-card {
            background: var(--at-bg-stat);
            border-color: var(--at-celadon);
            box-shadow: var(--at-shadow-card);
        }

        .history-ver-tag {
            color: var(--at-celadon);
        }
    }
}

.history-rail {
    width: 20px;
    flex-shrink: 0;
    display: flex;
    flex-direction: column;
    align-items: center;
}

.history-line {
    width: 2px;
    flex: 1;
    background: var(--at-border-warm);
}

.history-line-top {
    flex: 0 0 14px;
}

.history-dot {
    width: 10px;
    height: 10px;
    border-radius: 50%;
    border: 2px solid var(--at-border-warm);
    background: var(--at-bg-card);
    flex-shrink: 0;
    transition: transform 0.2s ease, background-color 0.2s ease, border-color 0.2s ease, box-shadow 0.2s ease;
    z-index: 1;
}

.history-card {
    flex: 1;
    min-width: 0;
    margin: 0 0 10px 6px;
    padding: 8px 10px;
    border-radius: 8px;
    border: 1px solid transparent;
    transition: background-color 0.2s ease, border-color 0.2s ease, box-shadow 0.2s ease;
}

.history-node-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 6px;
}

.history-ver-tag {
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 12px;
    font-weight: 700;
    color: var(--at-text-regular);
}

.history-node-title {
    margin-top: 0;
    font-size: 13px;
    font-weight: 500;
    color: var(--at-text-main);
    line-height: 1.4;
    overflow: hidden;
    white-space: nowrap;

    .history-node-head + & {
        margin-top: 5px;
    }

    &.is-scrolling {
        mask-image: linear-gradient(90deg, #000 88%, transparent);
        -webkit-mask-image: linear-gradient(90deg, #000 88%, transparent);

        .history-node-title-text {
            display: inline-block;
            overflow: visible;
            text-overflow: clip;
            will-change: transform;
            animation: history-title-marquee var(--scroll-duration, 3s) ease-in-out infinite alternate;
        }
    }
}

.history-node-title-text {
    display: block;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
}

.history-node-time {
    margin-top: 4px;
    font-size: 11px;
    color: var(--at-text-secondary);
}

@keyframes history-title-marquee {
    0%, 15% {
        transform: translateX(0);
    }
    85%, 100% {
        transform: translateX(calc(-1 * var(--scroll-dist, 0px)));
    }
}

.history-reader {
    flex: 1;
    min-width: 0;
    overflow-y: auto;
    padding-top: 20px;
}

.preview-wrapper {
    width: 100%;
}

.preview-reader {
    width: 100%;
}

@media (max-width: 768px) {
    .history-layout {
        flex-direction: column;
    }

    .history-sidebar {
        width: 100%;
        max-height: 220px;
        border-left: none;
        border-top: 1px solid var(--at-border-warm);

        &.is-collapsed {
            width: 100%;
            max-height: 46px;

            .history-sidebar-header {
                justify-content: space-between;
                padding: 0 12px;
            }
        }
    }

    .history-collapsed-strip {
        display: none;
    }
}

.preview-container {
    padding: 0 40px 40px;
    max-width: 800px;
    margin: 0 auto;

    .article-title {
        margin-top: 0;
        font-size: 28px;
        font-weight: 700;
        color: var(--at-text-main);
        line-height: 1.4;
        margin-bottom: 20px;
    }

    .article-meta {
        display: flex;
        justify-content: space-between;
        align-items: center;
        margin-bottom: 20px;

        .meta-item {
            display: inline-flex;
            align-items: center;
            gap: 5px;
            font-size: 13px;
            color: var(--at-text-secondary);
            margin-right: 20px;

            .el-icon {
                font-size: 15px;
            }
        }

        .meta-right {
            display: flex;
            gap: 10px;
        }
    }

    .article-content {
        font-size: 16px;
        line-height: 1.8;
        color: var(--at-text-main);
        letter-spacing: 0.5px;

        :deep(img) {
            max-width: 100%;
            height: auto;
            border-radius: 4px;
            display: block;
            margin: 20px auto;
        }

        :deep(p) {
            margin-bottom: 1.5em;
        }

        :deep(blockquote) {
            border-left: 4px solid var(--at-border-warm);
            padding-left: 16px;
            color: var(--at-text-secondary);
            font-style: italic;
            margin: 20px 0;
        }
    }
}
</style>
