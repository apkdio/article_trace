<script setup>
import {computed} from 'vue'
import {Search, Refresh, Sunny, Moon, Bell} from '@element-plus/icons-vue'
import router from '@/router/index.js'
import {userInfoStore} from '@/stores/userInfo.js'
import {themeStore} from '@/stores/theme.js'
import {goPersonalCenter, logout as doLogout} from '@/utils/auth.js'
import SearchTypeInput from '@/components/SearchTypeInput.vue'
import NotificationBell from '@/components/NotificationBell.vue'
import UserMenu from '@/components/UserMenu.vue'

const search = defineModel('search', {default: ''})
const searchType = defineModel('searchType', {type: Number, default: 0})

defineProps({
    logoEnabled: {type: Boolean, default: true},
    showReset: {type: Boolean, default: false},
    placeholder: {type: String, default: '搜索感兴趣的内容...'},
})
const emit = defineEmits(['search', 'reset'])
const store = userInfoStore()
const theme = themeStore()
const isLogin = computed(() => Boolean(store.id))

const onUserCommand = (command) => {
    if (command === 'profile') goPersonalCenter()
    else if (command === 'logout') doLogout()
}
</script>

<template>
    <el-header class="custom-header">
        <div class="logo-area" v-if="logoEnabled" @click="router.push({name: 'PublicHome'})">
            <div class="logo-img"></div>
        </div>
        <div class="spacer-div"></div>
        <div class="search-section">
            <SearchTypeInput v-model:search="search" v-model:search-type="searchType"
                             :placeholder="placeholder" @search="emit('search')"/>
            <el-tooltip class="box-item" effect="light" content="搜索" placement="bottom">
                <el-button :icon="Search" circle @click="emit('search')"/>
            </el-tooltip>
            <el-tooltip v-if="showReset" class="box-item" effect="light" content="重置" placement="bottom">
                <el-button :icon="Refresh" circle @click="emit('reset')"/>
            </el-tooltip>
            <el-tooltip class="box-item" effect="light"
                        :content="theme.isDark ? '切换亮色模式' : '切换暗黑模式'" placement="bottom">
                <el-button :icon="theme.isDark ? Sunny : Moon" circle @click="theme.toggleTheme"/>
            </el-tooltip>
            <el-tooltip v-if="isLogin && store.sessionReady" class="box-item" effect="light"
                        content="通知" placement="bottom">
                <NotificationBell v-slot="{ open }">
                    <el-button :icon="Bell" circle @click="open"/>
                </NotificationBell>
            </el-tooltip>
        </div>
        <div class="spacer-div"></div>
        <div class="user-area-wrapper">
            <div class="user-action">
                <el-button v-if="!isLogin" type="primary" plain round @click="router.push({name: 'Login'})">登录</el-button>
                <UserMenu v-else show-welcome @command="onUserCommand"/>
            </div>
        </div>
    </el-header>
</template>

<style lang="scss" scoped>
.custom-header {
    background: var(--at-bg-header);
    height: 80px !important;
    display: flex;
    align-items: center;
    box-sizing: border-box;
    border-bottom: 1px solid var(--at-border-warm);
    box-shadow: 0 2px 12px rgba(44, 42, 38, 0.04);
    margin-bottom: 20px;
    z-index: 100;
    position: fixed;
    width: 100%;

    .logo-area {
        display: flex;
        align-items: center;
        height: 100%;
        cursor: pointer;

        .logo-img {
            width: 120px;
            height: 100%;
            background: url('@/assets/logo.png') no-repeat center / 120px auto;
            margin-bottom: 5px;
        }
    }

    .spacer-div {
        flex: 1;
    }

    .search-section {
        display: flex;
        align-items: center;
        gap: 10px;
        flex-shrink: 0;

        :deep(.el-button + .el-button) {
            margin-left: 0;
        }
    }

    .user-area-wrapper {
        display: flex;
        align-items: center;
        justify-content: flex-end;
        min-width: 260px;
        flex-shrink: 0;
    }

    .user-action {
        display: flex;
        align-items: center;
        width: auto;
    }
}

@media (max-width: 768px) {
    .custom-header {
        height: auto !important;
        min-height: 70px;
        padding: 10px 12px;
        flex-wrap: wrap;
        margin-bottom: 0;

        .logo-area {
            flex-shrink: 0;
            min-width: 80px;
            margin-right: auto;

            .logo-img {
                width: 60px;
                height: 30px;
                background: url('@/assets/logo.png') no-repeat center / cover;
            }
        }

        .spacer-div {
            display: none;
        }

        .search-section {
            order: 3;
            width: 100%;
            margin-top: 12px;
            gap: 8px;

            .el-button {
                padding: 8px;
            }
        }

        .user-area-wrapper {
            min-width: auto;
            flex-shrink: 1;
            gap: 8px;
        }
    }
}
</style>
