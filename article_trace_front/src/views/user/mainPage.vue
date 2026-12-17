<script setup>
import {computed, onMounted} from 'vue'
import {
    Avatar,
    Crop,
    EditPen,
    HomeFilled,
    Management,
    Promotion,
    Star,
    Tools,
    User,
    UserFilled
} from '@element-plus/icons-vue'
import {useRoute} from 'vue-router'
import {userInfoStore} from "@/stores/userInfo.js";
import {reviewSummaryStore} from "@/stores/reviewSummary.js";
import UserLayout from '@/components/UserLayout.vue'
import {ROLE} from "@/constants/role.js";

const route = useRoute()

// 审核中心待办数：与审核中心页共用一份 store，页面里处置完会刷新它，
// 菜单角标因此能「当场掉」，不必轮询。非站长拿不到也不算错——后端会拒。
const reviewSummary = reviewSummaryStore()
const reviewPending = computed(() => reviewSummary.total())

onMounted(() => {
    // 与审核中心共用缓存：刚拉过则复用，超过 30 秒再刷新
    if (userInfoStore().type === ROLE.MASTER) reviewSummary.refresh({maxAge: 30_000})
})
</script>

<template>
    <UserLayout
        :default-active="route.path === '/' || route.path === '' ? '/mainPage' : route.path"
        default-nickname="匿名作者"
    >
        <template #menu>
            <el-menu-item index="/home">
                <el-icon>
                    <HomeFilled/>
                </el-icon>
                <small class="menu-mini-label">首页</small>
                <template #title><span>首页</span></template>
            </el-menu-item>
            <el-menu-item index="/article/category">
                <el-icon>
                    <Management/>
                </el-icon>
                <small class="menu-mini-label">分类</small>
                <template #title><span>文章分类</span></template>
            </el-menu-item>
            <el-menu-item index="/article/list">
                <el-icon>
                    <Promotion/>
                </el-icon>
                <small class="menu-mini-label">文章</small>
                <template #title><span>文章管理</span></template>
            </el-menu-item>
            <el-menu-item index="/review/center" v-if="userInfoStore().type === ROLE.MASTER">
                <el-icon>
                    <Avatar/>
                </el-icon>
                <small class="menu-mini-label">审核</small>
                <span v-if="reviewPending > 0" class="review-badge">
                    {{ reviewPending > 99 ? '99+' : reviewPending }}
                </span>
                <template #title><span>审核中心</span></template>
            </el-menu-item>

            <el-sub-menu index="/user">
                <template #title>
                    <el-icon>
                        <UserFilled/>
                    </el-icon>
                    <span>个人中心</span>
                    <small class="menu-mini-label">我的</small>
                </template>
                <el-menu-item index="/user/info">
                    <el-icon>
                        <User/>
                    </el-icon>
                    <span>基本资料</span>
                </el-menu-item>
                <el-menu-item index="/user/updateLogo">
                    <el-icon>
                        <Crop/>
                    </el-icon>
                    <span>更换头像</span>
                </el-menu-item>
                <el-menu-item index="/user/updatePassword">
                    <el-icon>
                        <EditPen/>
                    </el-icon>
                    <span>修改密码</span>
                </el-menu-item>
                <el-menu-item index="/user/favorites">
                    <el-icon>
                        <Star/>
                    </el-icon>
                    <span>我的收藏</span>
                </el-menu-item>
                <el-menu-item index="/user/accountManage" v-if="userInfoStore().type === ROLE.MASTER">
                    <el-icon>
                        <Tools/>
                    </el-icon>
                    <span>账户管理</span>
                </el-menu-item>
            </el-sub-menu>
        </template>
    </UserLayout>
</template>
