<script setup>
import {ref, computed, onMounted, onBeforeUnmount} from 'vue'
import {useRoute} from 'vue-router'
import {CaretBottom, DArrowLeft, HomeFilled, SwitchButton, Sunny, Moon} from '@element-plus/icons-vue'
import avatar from '@/assets/defaultLogo.jpg'
import {checkTime} from '@/utils/timeCheck.js'
import {userInfoStore} from '@/stores/userInfo.js'
import {themeStore} from '@/stores/theme.js'
import router from '@/router/index.js'
import {logout as doLogout} from '@/utils/auth.js'
import UserTypeTag from '@/components/UserTypeTag.vue'
import NotificationBell from '@/components/NotificationBell.vue'

defineProps({
    defaultActive: {type: String, default: ''},
    defaultNickname: {type: String, default: '匿名用户'}
})

const ASIDE_STORAGE_KEY = 'article_trace_aside_collapsed'
const timeCheck = checkTime()
const route = useRoute()

const isCollapsed = ref(localStorage.getItem(ASIDE_STORAGE_KEY) === '1')
const isMobile = ref(false)
// 窄屏强制收成 72px 窄轨，但不写回 localStorage，避免手机端访问把桌面端习惯改掉
const effectiveCollapsed = computed(() => isMobile.value || isCollapsed.value)

const toggleCollapse = () => {
    if (isMobile.value) return
    isCollapsed.value = !isCollapsed.value
    localStorage.setItem(ASIDE_STORAGE_KEY, isCollapsed.value ? '1' : '0')
}

let mobileMedia = null
const onMediaChange = (e) => {
    isMobile.value = e.matches
}

onMounted(() => {
    mobileMedia = window.matchMedia('(max-width: 768px)')
    isMobile.value = mobileMedia.matches
    mobileMedia.addEventListener('change', onMediaChange)
})

onBeforeUnmount(() => {
    mobileMedia?.removeEventListener('change', onMediaChange)
})

const logout = (command) => {
    switch (command) {
        case 'back':
            router.push({name: 'PublicHome'})
            break
        case 'logout':
            doLogout()
    }
}
</script>

<template>
    <el-container class="layout-container">
        <el-aside :width="effectiveCollapsed ? '72px' : '200px'" :class="{ 'is-collapsed': effectiveCollapsed }">
            <div class="el-aside__logo" :title="effectiveCollapsed ? '文迹' : ''"></div>
            <el-menu
                :default-active="defaultActive"
                :collapse="effectiveCollapsed"
                :collapse-transition="false"
                background-color="transparent"
                popper-effect="light"
                popper-class="aside-menu-popper"
                :router="true"
                unique-opened
                class="custom-menu"
            >
                <slot name="menu"></slot>
            </el-menu>
            <el-tooltip
                v-if="!isMobile"
                effect="light"
                content="展开边栏"
                placement="right"
                :disabled="!effectiveCollapsed"
            >
                <div
                    class="aside-collapse-toggle"
                    role="button"
                    tabindex="0"
                    :aria-label="effectiveCollapsed ? '展开边栏' : '收起边栏'"
                    @click="toggleCollapse"
                    @keydown.enter.prevent="toggleCollapse"
                    @keydown.space.prevent="toggleCollapse"
                >
                    <el-icon class="toggle-icon"><DArrowLeft/></el-icon>
                    <span class="toggle-label">收起边栏</span>
                </div>
            </el-tooltip>
        </el-aside>

        <el-container>
            <el-header>
                <div class="header-welcome">
                    <span class="greet">{{ timeCheck }}</span>
                    <span class="user-name">{{ userInfoStore().nickname ? userInfoStore().nickname : defaultNickname }}</span>
                    <UserTypeTag :type="userInfoStore().type"/>
                </div>
                <div class="last-time-container">
                    <p class="label">上次登录时间</p>
                    <p class="value">{{ userInfoStore().lastLogin }}</p>
                </div>
                <el-tooltip
                    effect="light"
                    :content="themeStore().isDark ? '切换亮色模式' : '切换暗黑模式'"
                    placement="bottom"
                >
                    <el-button :icon="themeStore().isDark ? Sunny : Moon" circle class="header-theme-toggle" @click="themeStore().toggleTheme"/>
                </el-tooltip>
                <!-- 铃铛与通知抽屉由组件统一提供，外观沿用默认的图标样式 -->
                <NotificationBell class="header-notify"/>
                <el-dropdown placement="bottom-end" @command="logout">
                    <span class="el-dropdown__box">
                        <el-avatar :src="userInfoStore().userPicThumbSrc || avatar"/>
                        <el-icon class="arrow">
                            <CaretBottom/>
                        </el-icon>
                    </span>
                    <template #dropdown>
                        <el-dropdown-menu>
                            <el-dropdown-item command="back" :icon="HomeFilled">返回</el-dropdown-item>
                            <el-dropdown-item command="logout" :icon="SwitchButton">退出登录</el-dropdown-item>
                        </el-dropdown-menu>
                    </template>
                </el-dropdown>
            </el-header>

            <el-main>
                <div class="router-content">
                    <router-view></router-view>
                </div>
            </el-main>
            <el-footer>© {{ new Date().getFullYear() }} 文迹 · MIT License</el-footer>
        </el-container>

    </el-container>
</template>

<style lang="scss" scoped>
.layout-container {
    height: 100vh;
    background-color: var(--at-bg-page);
    display: flex;

    .el-aside {
        background-color: var(--at-bg-aside);
        border-right: 1px solid var(--at-border-warm);
        display: flex;
        flex-direction: column;
        overflow: hidden;
        transition: width 0.24s cubic-bezier(0.22, 1, 0.36, 1);

        &__logo {
            height: 80px;
            margin: 10px 0;
            background: url('@/assets/logo.png') no-repeat center / 90px auto;
            opacity: 0.85;
            flex-shrink: 0;
            transition: height 0.24s, margin 0.24s;
        }

        &.is-collapsed .el-aside__logo {
            height: 56px;
            margin: 8px 0 4px;
            background-image: url('@/assets/logo_only.png');
            background-size: 38px auto;
        }

        .custom-menu {
            flex: 1;
            min-height: 0;
            width: 100%;
            overflow-y: auto;
            overflow-x: hidden;
            border-right: none;

            :deep(.el-menu-item), :deep(.el-sub-menu__title) {
                margin: 2px 10px;
                border-radius: 6px;
                height: 48px;
                line-height: 48px;
                display: flex;
                align-items: center;
                color: var(--at-text-regular);

                span:not(.review-badge) {
                    display: inline-block;
                    height: 48px;
                    line-height: 48px;
                    vertical-align: middle;
                }
            }

            :deep(.menu-mini-label) {
                display: none;
            }

            /* 审核中心角标：默认插槽里跟在图标后，展开态靠 order 推到最右，折叠态缩成图标右上角小红点 */
            :deep(.review-badge) {
                order: 99;
                margin-left: auto;
                align-self: center;
                box-sizing: border-box;
                min-width: 18px;
                height: 18px;
                text-align: center;
                background: #f56c6c;
                color: #fff;
                border-radius: 9px;
                padding: 0 6px;
                font-size: 12px;
                line-height: 18px;
                flex-shrink: 0;
            }

            :deep(.el-menu--inline) {
                background-color: var(--at-bg-stat);
                border-radius: 6px;
                margin: 0 10px;
                padding: 0;
                overflow: hidden;

                .el-menu-item {
                    padding-left: 48px;
                    margin: 0;
                }
            }

            :deep(.el-menu-item) {
                &.is-active {
                    background-color: var(--at-bg-card);
                    color: var(--at-celadon);
                    font-weight: 600;
                    box-shadow: 0 2px 8px rgba(44, 42, 38, 0.05);
                }
            }

            /* 方案三折叠态（72px 窄轨 + 底部 2 字微标签 + Hover 右侧弹出） */
            &.el-menu--collapse {
                width: 100%;

                :deep(> .el-menu-item),
                :deep(> .el-sub-menu > .el-sub-menu__title) {
                    margin: 4px 6px;
                    padding: 6px 0;
                    height: 54px;
                    line-height: 1;
                    display: flex;
                    flex-direction: column;
                    justify-content: center;
                    align-items: center;
                    gap: 4px;
                }

                :deep(.el-menu-item .el-menu-tooltip__trigger) {
                    padding: 0;
                    display: flex;
                    flex-direction: column;
                    justify-content: center;
                    align-items: center;
                    gap: 4px;
                }

                :deep(.el-icon) {
                    margin: 0;
                    width: auto;
                    font-size: 18px;
                    line-height: 1;
                }

                :deep(> .el-sub-menu > .el-sub-menu__title > span:not(.menu-mini-label)),
                :deep(.el-sub-menu__icon-arrow) {
                    display: none;
                }

                :deep(.menu-mini-label) {
                    display: block;
                    width: auto;
                    height: auto;
                    visibility: visible;
                    overflow: visible;
                    font-size: 11px;
                    line-height: 1;
                    letter-spacing: 0.5px;
                    color: inherit;
                }

                :deep(> .el-sub-menu.is-active > .el-sub-menu__title) {
                    background-color: var(--at-bg-card);
                    color: var(--at-celadon);
                    font-weight: 600;
                    box-shadow: 0 2px 8px rgba(44, 42, 38, 0.05);
                }

                :deep(.review-badge) {
                    position: absolute;
                    top: 5px;
                    right: 14px;
                    margin-left: 0;
                    min-width: 15px;
                    height: 15px;
                    line-height: 15px;
                    padding: 0 4px;
                    font-size: 10px;
                    box-shadow: 0 0 0 2px var(--at-bg-aside);
                }
            }
        }

        .aside-collapse-toggle {
            height: 42px;
            flex-shrink: 0;
            border-top: 1px solid var(--at-border-warm);
            display: flex;
            align-items: center;
            justify-content: center;
            gap: 8px;
            color: var(--at-text-secondary);
            font-size: 12.5px;
            cursor: pointer;
            user-select: none;
            transition: background-color 0.18s, color 0.18s;

            &:hover {
                background: var(--at-bg-tint);
                color: var(--at-celadon);
            }

            .toggle-icon {
                font-size: 15px;
                transition: transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
            }
        }

        &.is-collapsed .aside-collapse-toggle {
            .toggle-label {
                display: none;
            }

            .toggle-icon {
                transform: rotate(180deg);
            }
        }
    }

    :deep(.el-sub-menu) {
        &.is-opened {
            > .el-menu--inline {
                display: block !important;
            }
        }
    }

    > .el-container {
        flex: 1;
        display: flex;
        flex-direction: column;
        min-height: 0;
    }

    .el-header {
        background: var(--at-bg-card);
        border-bottom: 1px solid var(--at-border-warm);
        display: flex;
        align-items: center;
        justify-content: space-between;
        padding: 0 20px;
        height: 60px;
        box-shadow: 0 1px 4px rgba(44, 42, 38, 0.03);
        z-index: 10;
        flex-shrink: 0;

        .header-welcome {
            .greet {
                color: var(--at-text-secondary);
                font-weight: bold;
                font-size: 16px;
                font-family: "Microsoft YaHei", serif;
            }

            .user-name {
                color: var(--at-text-main);
                font-weight: bold;
                font-family: 等线, serif;
                margin-left: 5px;
                font-size: 18px;
            }
        }


    }

    .el-main {
        padding: 10px;
        flex: 1;
        display: flex;
        flex-direction: column;
        min-height: 0;

        .router-content {
            background: var(--at-bg-card);
            border: 1px solid var(--at-border-warm);
            flex: 1;
            border-radius: 8px;
            padding: 24px;
            overflow: auto;
            position: relative;
        }
    }

    .el-footer {
        display: flex;
        justify-content: center;
        font-size: 12px;
        color: var(--at-text-secondary);
        background: transparent;
        height: 22px !important;
    }
}

// 铃铛样式已移入 NotificationBell，这里只负责在本布局里的间距
.header-theme-toggle {
    margin-right: 14px;
}

.header-notify {
    margin-right: 16px;

    :deep(.notify-badge) {
        cursor: pointer;

        .notify-bell {
            color: var(--at-text-regular);
            transition: color 0.2s;
            display: block;

            &:hover {
                color: var(--at-celadon);
            }
        }
    }
}

.last-time-container {
    margin-left: auto;
    margin-right: 10px;
    text-align: right;

    .label {
        font-size: 11px;
        color: var(--at-text-secondary);
        margin: 0;
    }

    .value {
        font-size: 12px;
        color: var(--at-text-regular);
        margin: 0;
    }
}

@media (max-width: 768px) {
    .layout-container {
        .el-header {
            padding: 0 12px;

            .header-welcome {
                .greet {
                    display: none;
                }

                .user-name {
                    font-size: 14px;
                    max-width: 80px;
                    overflow: hidden;
                    text-overflow: ellipsis;
                    white-space: nowrap;
                }

                .el-tag {
                    display: none;
                }
            }

            .last-time-container {
                display: none;
            }

            .el-dropdown__box {
                padding: 0;

                .arrow {
                    display: none;
                }
            }
        }

        .el-main {
            padding: 8px;

            .router-content {
                padding: 16px;
                border-radius: 4px;
            }
        }

        .el-footer {
            font-size: 10px;
            height: 20px !important;
            color: #ccc;
        }
    }
}
</style>

<style lang="scss">
/* 折叠态 Hover 子菜单弹出卡：Teleport 到 body 下，需要用 popper-class 独立适配昼夜主题。
   ElSubMenu 的弹出壳带 .is-pure（单层 Tooltip 不带），先把外壳背景和 4px 方边框清掉，避免在 10px 圆角外露出白角 */
.el-popper.is-pure.is-light.aside-menu-popper {
    background: transparent;
    border: none;
    box-shadow: none;
    border-radius: 10px;
}

.el-menu--popup-container.aside-menu-popper {
    .el-menu--popup {
        min-width: 168px;
        padding: 6px;
        border-radius: 10px;
        background-color: var(--at-bg-card);
        border: 1px solid var(--at-border-warm);
        box-shadow: var(--at-shadow-dropdown);

        .el-menu-item {
            height: 40px;
            line-height: 40px;
            border-radius: 6px;
            margin: 2px 0;
            padding: 0 12px;
            color: var(--at-text-regular);
            font-size: 13.5px;
            gap: 8px;

            .el-icon {
                margin-right: 2px;
                font-size: 16px;
            }

            &:hover {
                background-color: var(--at-bg-tint);
                color: var(--at-text-main);
            }

            &.is-active {
                background-color: var(--at-celadon-tag-bg);
                color: var(--at-celadon);
                font-weight: 600;
            }
        }
    }
}
</style>
