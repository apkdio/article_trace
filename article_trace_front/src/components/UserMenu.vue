<script setup>
import {CaretBottom, HomeFilled, SwitchButton, User} from '@element-plus/icons-vue'
import avatar from '@/assets/defaultLogo.jpg'
import {userInfoStore} from '@/stores/userInfo.js'
import {ROLE_LABELS} from '@/constants/role.js'
import UserTypeTag from '@/components/UserTypeTag.vue'

defineProps({
    showWelcome: {type: Boolean, default: true},
    showProfile: {type: Boolean, default: true},
    showBack: {type: Boolean, default: false},
    avatarSize: {type: Number, default: 36},
})
defineEmits(['command'])

const store = userInfoStore()
</script>

<template>
    <el-dropdown placement="bottom-end" @command="(cmd) => $emit('command', cmd)">
        <span class="el-dropdown__box">
            <span v-if="showWelcome" class="welcome-text">欢迎回来！
                <span class="username">{{ store.nickname || '匿名用户' }}</span>
                <UserTypeTag v-if="ROLE_LABELS[store.type]" :type="store.type" round class="menu-role-tag"/>
            </span>
            <el-avatar :size="avatarSize" :src="store.userPicThumbSrc || avatar"/>
            <el-icon class="arrow"><CaretBottom/></el-icon>
        </span>
        <template #dropdown>
            <el-dropdown-menu>
                <el-dropdown-item v-if="showProfile" command="profile" :icon="User">个人中心</el-dropdown-item>
                <el-dropdown-item v-if="showBack" command="back" :icon="HomeFilled">返回</el-dropdown-item>
                <el-dropdown-item command="logout" :icon="SwitchButton">退出登录</el-dropdown-item>
            </el-dropdown-menu>
        </template>
    </el-dropdown>
</template>

<style lang="scss" scoped>
.welcome-text {
    font-size: 15px;
    text-align: right;
    color: var(--at-text-regular);
    white-space: nowrap;

    .username {
        color: var(--at-text-main);
        text-align: center;
        font-weight: 600;
        padding: 0 5px 0 2px;
    }
}

.menu-role-tag {
    margin-bottom: 2px;
}

@media (max-width: 768px) {
    .welcome-text {
        display: inline-flex;
        align-items: center;
        font-size: 13px;

        .username {
            display: inline-block;
            max-width: 80px;
            overflow: hidden;
            text-overflow: ellipsis;
            vertical-align: bottom;
        }
    }
}
</style>
