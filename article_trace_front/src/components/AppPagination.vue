<script setup>
defineOptions({inheritAttrs: false})

defineProps({
    total: {type: Number, default: 0},
    currentPage: {type: Number, default: 1},
    pageSize: {type: Number, default: 10},
    pageSizes: {type: Array, default: () => [10, 20, 50]},
    layout: {type: String, default: 'prev, pager, next'},
    background: {type: Boolean, default: false},
    small: {type: Boolean, default: false},
})
defineEmits(['update:currentPage', 'update:pageSize', 'size-change', 'current-change'])
</script>

<template>
    <el-pagination
        v-bind="$attrs"
        :total="total"
        :current-page="currentPage"
        :page-size="pageSize"
        :page-sizes="pageSizes"
        :layout="layout"
        :background="background"
        :small="small"
        @update:current-page="$emit('update:currentPage', $event)"
        @update:page-size="$emit('update:pageSize', $event)"
        @size-change="$emit('size-change', $event)"
        @current-change="$emit('current-change', $event)"
    />
</template>
