<script setup>
defineProps({
    label: {type: String, default: ''},
    value: {type: [String, Number], default: ''},
    color: {type: String, default: 'blue'}
})
</script>

<template>
    <div class="stat-item">
        <div class="stat-icon" :class="color">
            <slot name="icon"></slot>
        </div>
        <div class="stat-content">
            <span class="stat-label">{{ label }}</span>
            <span class="stat-value">{{ value }}</span>
        </div>
    </div>
</template>

<style lang="scss" scoped>
.stat-item {
    background: var(--at-bg-stat);
    border: 1px solid var(--at-border-warm);
    border-radius: 12px;
    padding: 16px 20px;
    display: flex;
    align-items: center;
    gap: 15px;
    transition: all 0.3s;

    &:hover {
        background: var(--at-bg-card);
        border-color: var(--at-celadon);
        box-shadow: var(--at-shadow-card);
    }

    .stat-icon {
        width: 44px;
        height: 44px;
        border-radius: 10px;
        display: flex;
        align-items: center;
        justify-content: center;
        font-size: 20px;

        &.purple {
            background: var(--at-stat-purple-bg);
            color: var(--at-stat-purple-color);
        }

        &.blue {
            background: var(--at-stat-blue-bg);
            color: var(--at-stat-blue-color);
        }

        &.indigo {
            background: var(--at-celadon-tag-bg);
            color: var(--at-celadon);
        }

        &.green {
            background: var(--at-stat-green-bg);
            color: var(--at-stat-green-color);
        }
    }

    .stat-content {
        display: flex;
        flex-direction: column;

        .stat-label {
            font-size: 12px;
            color: var(--at-text-secondary);
        }

        .stat-value {
            font-size: 20px;
            font-weight: 700;
            color: var(--at-text-main);
        }
    }
}
</style>
