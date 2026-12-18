<script setup>
import {ArrowDown, ArrowRight} from '@element-plus/icons-vue'

const collapsed = defineModel('collapsed', {type: Boolean, default: false})
defineProps({
    items: {type: Array, default: () => []},
    activeId: {type: String, default: ''},
})
defineEmits(['select'])
</script>

<template>
    <div v-if="items.length > 1" class="toc-card">
        <div class="toc-head" @click="collapsed = !collapsed">
            <span class="toc-title">目录</span>
            <span class="toc-count">{{ items.length }} 节</span>
            <el-icon class="toc-toggle">
                <ArrowDown v-if="!collapsed"/>
                <ArrowRight v-else/>
            </el-icon>
        </div>
        <ul v-show="!collapsed" class="toc-list">
            <li v-for="item in items" :key="item.id"
                :class="['toc-item', 'level-' + item.level, {active: item.id === activeId}]"
                :title="item.text"
                @click="$emit('select', item.id)">
                {{ item.text }}
            </li>
        </ul>
    </div>
</template>

<style lang="scss" scoped>
.toc-card {
    position: sticky;
    top: 96px;
    z-index: 5;
    background: var(--at-bg-card);
    border: 1px solid var(--at-border-warm);
    border-radius: 10px;
    padding: 10px 6px 8px;
    box-shadow: var(--at-shadow-card);

    .toc-head {
        display: flex;
        align-items: center;
        gap: 8px;
        padding: 2px 10px 8px;
        cursor: pointer;
        user-select: none;

        .toc-title {
            font-weight: 600;
            color: var(--at-text-main);
        }

        .toc-count {
            font-size: 12px;
            color: var(--at-text-secondary);
        }

        .toc-toggle {
            margin-left: auto;
            color: var(--at-text-secondary);
        }
    }

    .toc-list {
        list-style: none;
        margin: 0;
        padding: 6px 0 0;
        max-height: 46vh;
        overflow-y: auto;
        border-top: 1px dashed var(--at-border-warm);
    }

    .toc-item {
        font-size: 13px;
        line-height: 1.5;
        color: var(--at-text-regular);
        padding: 4px 10px;
        border-radius: 6px;
        cursor: pointer;
        overflow: hidden;
        text-overflow: ellipsis;
        white-space: nowrap;
        transition: background 0.15s, color 0.15s;

        &:hover {
            background: var(--at-row-hover);
            color: var(--at-celadon);
        }

        &.active {
            background: var(--at-row-hover);
            color: var(--at-celadon);
            font-weight: 600;
        }

        &.level-2 {
            padding-left: 24px;
        }

        &.level-3 {
            padding-left: 38px;
            font-size: 12.5px;
        }
    }
}

@media (max-width: 768px) {
    .toc-card {
        position: static;
    }
}
</style>
