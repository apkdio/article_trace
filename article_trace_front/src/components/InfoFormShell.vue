<script setup>
import PageHeader from '@/components/PageHeader.vue'

defineProps({
    title: {type: String, default: ''},
    subtitle: {type: String, default: ''}
})
</script>

<template>
    <div class="user-info-container">
        <PageHeader :title="title" :subtitle="subtitle"/>

        <div class="info-content">
            <slot></slot>
        </div>
    </div>
</template>

<style lang="scss" scoped>
.user-info-container {
    padding: 10px;
    animation: fadeIn 0.5s ease-out forwards;
}

.info-content {
    background: transparent;
    padding: 20px 0;
}
</style>
