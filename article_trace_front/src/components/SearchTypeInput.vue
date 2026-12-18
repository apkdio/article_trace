<script setup>
import {Search} from '@element-plus/icons-vue'

const search = defineModel('search', {default: ''})
const searchType = defineModel('searchType', {type: Number, default: 0})

defineProps({
    placeholder: {type: String, default: '搜索感兴趣的内容...'},
    clearable: {type: Boolean, default: false},
})
defineEmits(['search', 'clear'])
</script>

<template>
    <div class="search-input-composite">
        <div class="search-type-segmented">
            <span :class="{active: String(searchType) !== '1'}" @click="searchType = 0">标题</span>
            <span :class="{active: String(searchType) === '1'}" @click="searchType = 1">作者</span>
        </div>
        <el-input v-model="search" :placeholder="placeholder" :prefix-icon="Search"
                  class="custom-search" :clearable="clearable"
                  @keyup.enter="$emit('search')" @clear="$emit('clear')"/>
    </div>
</template>

<style lang="scss" scoped>
.search-input-composite {
    display: flex;
    align-items: center;
    background: var(--at-bg-tint);
    border: 1px solid var(--at-border-warm);
    border-radius: 20px;
    padding: 3px 10px 3px 4px;
    height: 36px;
    width: 350px;
    transition: all 0.2s;

    &:focus-within {
        background: var(--at-bg-card);
        border-color: var(--at-celadon);
        box-shadow: var(--at-focus-ring);
    }
}

.search-type-segmented {
    display: inline-flex;
    background: var(--at-segmented-bg);
    border-radius: 16px;
    padding: 2px;
    margin-right: 4px;
    flex-shrink: 0;

    span {
        font-size: 12px;
        padding: 3px 10px;
        border-radius: 14px;
        color: var(--at-text-regular);
        cursor: pointer;
        user-select: none;
        transition: all 0.18s;
        line-height: 1.25;

        &.active {
            background: var(--at-bg-card);
            color: var(--at-celadon);
            font-weight: 600;
            box-shadow: var(--at-segmented-shadow);
        }
    }
}

.custom-search {
    flex: 1;
    min-width: 0;

    :deep(.el-input__wrapper) {
        border-radius: 20px;
        background-color: transparent !important;
        box-shadow: none !important;
        padding: 0 6px;
    }
}

@media (max-width: 768px) {
    .search-input-composite {
        flex: 1;
        width: auto;
    }
}
</style>
