<script setup>
defineProps({
    nickname: {type: String, default: ''},
    username: {type: String, default: ''},
})
</script>

<template>
    <div class="user-cell">
        <span class="nick">{{ nickname || '未设置昵称' }}</span>
        <span class="username">@{{ username }}</span>
    </div>
</template>

<style lang="scss" scoped>
.user-cell {
    display: flex;
    flex-direction: column;
    gap: 2px;

    .nick {
        color: var(--at-text-main);
        font-weight: 500;
    }

    .username {
        font-size: 12px;
        color: var(--at-text-secondary);
    }
}
</style>
