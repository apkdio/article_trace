<script setup>
import {computed, ref, onMounted} from 'vue'
import {Crop, EditPen, Promotion, Star, User, UserFilled} from '@element-plus/icons-vue'
import {useRoute} from 'vue-router'
import UserLayout from '@/components/UserLayout.vue'
import SideMenuGroup from '@/components/SideMenuGroup.vue'
import {getSiteFeatures} from "@/api/site.js"

const route = useRoute()

// 「申请成为作者」入口：线上做个人备案时会关掉（注册关了不再有新读者，
// 但存量账号仍能走到提交接口，所以这里和接口两边都要关）
const authorApplyEnabled = ref(true)
onMounted(async () => {
    const features = await getSiteFeatures()
    authorApplyEnabled.value = features.authorApplyEnabled
})

const centerItems = computed(() => [
    {index: '/reader/info', label: '基本资料', icon: User},
    {index: '/reader/updateLogo', label: '更换头像', icon: Crop},
    {index: '/reader/favorites', label: '我的收藏', icon: Star},
    {index: '/reader/updatePassword', label: '修改密码', icon: EditPen},
    ...(authorApplyEnabled.value ? [{index: '/reader/apply', label: '申请成为作者', icon: Promotion}] : []),
])
</script>

<template>
    <UserLayout
        :default-active="route.path === '/reader/home' ? '/reader/info' : route.path"
        default-nickname="匿名读者"
    >
        <template #menu>
            <SideMenuGroup index="/reader" title="个人中心" mini-label="我的" :icon="UserFilled"
                           :items="centerItems"/>
        </template>
    </UserLayout>
</template>
