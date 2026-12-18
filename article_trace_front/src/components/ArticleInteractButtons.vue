<script setup>
import {Star, StarFilled} from '@element-plus/icons-vue'
import LikeIcon from '@/components/LikeIcon.vue'

defineProps({
    liked: {type: Boolean, default: false},
    likeCount: {type: Number, default: 0},
    favorited: {type: Boolean, default: false},
    favoriteCount: {type: Number, default: 0},
    busyKey: {type: String, default: null},
    large: {type: Boolean, default: false},
})
defineEmits(['like', 'favorite'])
</script>

<template>
    <el-button class="interact-btn like-btn" :class="{active: liked, 'is-large': large}" round
               :loading="busyKey === 'like'" :disabled="busyKey != null" @click="$emit('like')">
        <template #icon>
            <el-icon class="interact-icon">
                <LikeIcon :active="liked"/>
            </el-icon>
        </template>
        {{ liked ? '已赞' : '点赞' }} {{ likeCount ?? 0 }}
    </el-button>
    <el-button class="interact-btn fav-btn" :class="{active: favorited, 'is-large': large}" round
               :loading="busyKey === 'favorite'" :disabled="busyKey != null" @click="$emit('favorite')">
        <template #icon>
            <el-icon class="interact-icon">
                <StarFilled v-if="favorited"/>
                <Star v-else/>
            </el-icon>
        </template>
        {{ favorited ? '已收藏' : '收藏' }} {{ favoriteCount ?? 0 }}
    </el-button>
</template>

<style lang="scss" scoped>
.interact-btn {
    height: 28px;
    padding: 0 12px;
    font-size: 12.5px;
    color: var(--at-text-regular);
    background: var(--at-bg-card);
    border-color: var(--at-border-warm);
    transition: color 0.18s, border-color 0.18s, background-color 0.18s;

    & + .interact-btn {
        margin-left: 0;
    }

    &.is-large {
        height: 36px;
        padding: 0 20px;
        font-size: 13.5px;
    }

    &:hover:not(.is-disabled) {
        color: var(--at-celadon);
        border-color: var(--at-celadon);
        background: var(--at-bg-card);
    }

    &.active:not(.is-loading) .interact-icon {
        animation: interact-pop 0.28s cubic-bezier(0.22, 1, 0.36, 1);
    }

    &.active.like-btn:not(.is-disabled) {
        color: var(--at-celadon);
        border-color: var(--at-celadon);
        background: var(--at-celadon-tag-bg);
    }

    &.active.fav-btn:not(.is-disabled) {
        color: var(--at-fav-active-color);
        border-color: var(--at-fav-active-color);
        background: var(--at-fav-active-bg);
    }
}

@keyframes interact-pop {
    0% {
        transform: scale(1);
    }
    45% {
        transform: scale(1.24);
    }
    100% {
        transform: scale(1);
    }
}
</style>
