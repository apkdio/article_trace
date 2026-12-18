<script setup>
import AppPagination from '@/components/AppPagination.vue'

defineProps({
    total: {type: Number, default: 0},
    currentPage: {type: Number, default: 1},
    pageSize: {type: Number, default: 10},
})
defineEmits(['size-change', 'current-change'])
</script>

<template>
    <AppPagination
        class="review-pager"
        background
        layout="total, sizes, prev, pager, next"
        :total="total"
        :current-page="currentPage"
        :page-size="pageSize"
        :page-sizes="[10, 20, 50]"
        @size-change="$emit('size-change', $event)"
        @current-change="$emit('current-change', $event)"
    />
</template>

<style lang="scss" scoped>
.review-pager {
    margin-top: 16px;
    justify-content: flex-end;
}
</style>
