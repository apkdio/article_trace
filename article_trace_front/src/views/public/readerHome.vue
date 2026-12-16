<script setup>
import {
    Crop,
    EditPen,
    Promotion,
    Star,
    User,
    UserFilled
} from '@element-plus/icons-vue'
import {useRoute} from 'vue-router'
import UserLayout from '@/components/UserLayout.vue'
import {ref, onMounted} from 'vue'
import {getSiteFeatures} from "@/api/site.js"

const route = useRoute()

// 「申请成为作者」入口：线上做个人备案时会关掉（注册关了不再有新读者，
// 但存量账号仍能走到提交接口，所以这里和接口两边都要关）
const authorApplyEnabled = ref(true)
onMounted(async () => {
    const features = await getSiteFeatures()
    authorApplyEnabled.value = features.authorApplyEnabled
})
</script>

<template>
    <UserLayout
        :default-active="route.path === '/reader/home' ? '/reader/info' : route.path"
        default-nickname="匿名读者"
    >
        <template #menu>
            <el-sub-menu index="/reader">
                <template #title>
                    <el-icon>
                        <UserFilled/>
                    </el-icon>
                    <span>个人中心</span>
                    <small class="menu-mini-label">我的</small>
                </template>
                <el-menu-item index="/reader/info">
                    <el-icon>
                        <User/>
                    </el-icon>
                    <span>基本资料</span>
                </el-menu-item>
                <el-menu-item index="/reader/updateLogo">
                    <el-icon>
                        <Crop/>
                    </el-icon>
                    <span>更换头像</span>
                </el-menu-item>
                <el-menu-item index="/reader/favorites">
                    <el-icon>
                        <Star/>
                    </el-icon>
                    <span>我的收藏</span>
                </el-menu-item>
                <el-menu-item index="/reader/updatePassword">
                    <el-icon>
                        <EditPen/>
                    </el-icon>
                    <span>修改密码</span>
                </el-menu-item>
                <el-menu-item index="/reader/apply" v-if="authorApplyEnabled">
                    <el-icon>
                        <Promotion/>
                    </el-icon>
                    <span>申请成为作者</span>
                </el-menu-item>
            </el-sub-menu>
        </template>
    </UserLayout>
</template>
