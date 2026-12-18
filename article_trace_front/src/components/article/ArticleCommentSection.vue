<script setup>
import {ChatLineRound, Delete} from '@element-plus/icons-vue'
import avatar from '@/assets/defaultLogo.jpg'
import {userInfoStore} from '@/stores/userInfo.js'
import {ROLE} from '@/constants/role.js'
import {COMMENT_MAX_LENGTH} from '@/constants/limits.js'
import ReportButton from '@/components/ReportButton.vue'
import AppPagination from '@/components/AppPagination.vue'

const content = defineModel('content', {type: String, default: ''})
defineProps({
    comments: {type: Array, default: () => []},
    total: {type: Number, default: 0},
    loading: {type: Boolean, default: false},
    enabled: {type: Boolean, default: true},
    canComment: {type: Boolean, default: false},
    isLogin: {type: Boolean, default: false},
    ownerId: {type: Number, default: null},
    pageNum: {type: Number, default: 1},
    pageSize: {type: Number, default: 10},
    busyKey: {type: String, default: null},
})
defineEmits(['add', 'delete', 'page'])
</script>

<template>
    <div class="comment-section">
        <div class="comment-divider">
            <span><el-icon><ChatLineRound/></el-icon> 评论交流 ({{ total }})</span>
        </div>

        <div class="comment-input-area" v-if="enabled">
            <div v-if="!canComment" class="comment-mask">
                <router-link v-if="!isLogin" target="_blank" :to="{name:'Login'}" class="mask-link login-type">
                    去登录
                </router-link>
                <router-link v-else target="_blank" :to="{name:'ReaderInfo'}" class="mask-link info-type">去完善资料
                </router-link>
                <span class="mask-text">后发表评论</span>
            </div>

            <el-input v-model="content" type="textarea" :rows="3" :disabled="!canComment"
                      placeholder="友善发言，记录思想..." :maxlength="COMMENT_MAX_LENGTH" show-word-limit/>
            <div class="comment-btn-row" v-if="canComment">
                <el-button type="primary" :disabled="!canComment" @click="$emit('add')">发表评论</el-button>
            </div>
        </div>
        <el-alert v-else class="comment-closed" type="info" :closable="false" show-icon
                  title="评论功能暂未开放"/>

        <div class="comment-pagination" v-if="total > 0">
            <AppPagination small background layout="prev, pager, next" :total="total"
                           :current-page="pageNum" :page-size="pageSize"
                           @current-change="$emit('page', $event)"/>
        </div>

        <div class="comment-list" v-loading="loading">
            <template v-if="comments.length > 0">
                <div v-for="item in comments" :key="item.id" class="comment-item">
                    <el-avatar :size="40" :src="item.userPicThumbSrc || avatar"/>
                    <div class="comment-main">
                        <div class="comment-user-info">
                            <span class="comment-nickname">{{ item.nickName }}</span>
                            <span class="comment-time">{{ item.createTime }}</span>
                            <span class="comment-email">< {{ item.email }} ></span>
                        </div>
                        <div class="comment-content">{{ item.content }}</div>
                    </div>
                    <div class="comment-action">
                        <ReportButton target-type="comment" :target-id="item.id" :owner-id="item.userId"/>
                        <el-button
                            v-if="isLogin && (userInfoStore().id === item.userId || userInfoStore().type === ROLE.MASTER || userInfoStore().id === ownerId)"
                            :icon="Delete" type="danger" link
                            :disabled="busyKey != null" :loading="busyKey === `comment:${item.id}`"
                            @click="$emit('delete', item.id)">删除
                        </el-button>
                    </div>
                </div>
            </template>
            <el-empty v-else-if="!loading" description="暂无评论，快来抢沙发吧~" :image-size="80"/>
        </div>
    </div>
</template>

<style lang="scss" scoped>
.comment-section {
    margin-top: 60px;

    .comment-list {
        position: relative;
        min-height: 80px;
    }

    .comment-divider {
        font-size: 18px;
        font-weight: 600;
        border-bottom: 2px solid var(--at-divider-warm);
        padding-bottom: 10px;
        margin-bottom: 20px;
    }

    .comment-input-area {
        position: relative;

        .comment-mask {
            position: absolute;
            top: 0;
            left: 0;
            width: 100%;
            height: 100%;
            z-index: 10;
            background: var(--at-mask-bg);
            backdrop-filter: blur(4px);
            display: flex;
            align-items: center;
            justify-content: center;
            border-radius: 4px;
            border: 1px solid var(--at-border-warm);

            .mask-link {
                font-size: 14px;
                font-weight: bold;
                text-decoration: none;

                &.login-type {
                    color: var(--at-celadon);
                }

                &.info-type {
                    color: var(--el-color-warning);
                }
            }
        }

        .comment-btn-row {
            display: flex;
            justify-content: flex-end;
            margin-top: 10px;
        }
    }

    .comment-list .comment-item {
        display: flex;
        gap: 15px;
        padding: 20px 0;
        border-bottom: 1px solid var(--at-divider-warm);

        .comment-main {
            flex: 1;

            .comment-user-info {
                margin-bottom: 8px;

                .comment-nickname {
                    font-weight: bold;
                    margin-right: 10px;
                    color: var(--at-text-main);
                }

                .comment-time {
                    font-size: 12px;
                    color: var(--at-text-secondary);
                    margin-right: 20px;
                }

                .comment-email {
                    font-size: 12px;
                    color: var(--at-text-secondary);
                }
            }

            .comment-content {
                font-size: 15px;
                color: var(--at-text-main);
                line-height: 1.6;
            }
        }
    }
}

@media (max-width: 768px) {
    .comment-section {
        margin-top: 40px;

        .comment-divider {
            font-size: 16px;
        }

        .comment-input-area {
            .comment-mask {
                height: 100%;
            }
        }

        .comment-list .comment-item {
            gap: 12px;

            .comment-main {
                .comment-user-info {
                    flex-wrap: wrap;

                    .comment-time,
                    .comment-email {
                        display: inline-block;
                        margin-top: 4px;
                    }
                }

                .comment-content {
                    font-size: 14px;
                }
            }
        }
    }
}
</style>
