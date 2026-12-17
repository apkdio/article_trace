<script setup>
import {computed, onBeforeUnmount, onMounted} from 'vue'
import {useRoute, useRouter} from 'vue-router'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import {userInfoStore} from "@/stores/userInfo.js";

const route = useRoute()
const router = useRouter()
const store = userInfoStore()
const transitionName = computed(() => {
  return route.meta.noTransition ? '' : 'page-slide-right'
})
// 顶层路由作为 key：跨顶层路由切换时强制重建，子路由切换时不重建
const viewKey = computed(() => {
  return route.matched.length > 0 ? (route.matched[0].path || route.path) : route.path
})

// 回到前台按最小间隔刷新用户信息（角色/昵称/头像可能被审核或后台修改）
const refreshOnActive = async () => {
  if (document.visibilityState === 'hidden' || !store.id) return
  await store.bootstrapSession({maxAge: 60_000})
  const current = router.currentRoute.value
  if (!current.meta?.roles) return
  if (!store.id) {
    router.push({name: 'Login', query: {redirect: current.fullPath}})
  } else if (!current.meta.roles.includes(store.type)) {
    router.replace({name: 'PublicHome'})
  }
}

// 其他标签页登录/登出/改资料后，通过 storage 同步本页登录态
const syncOtherTabs = (event) => {
  if (event.key !== 'userInfo') return
  const previousId = store.id
  const loggedIn = store.syncFromStorage(event.newValue)
  const switched = previousId != null && store.id != null && previousId !== store.id
  const current = router.currentRoute.value
  if (current.meta?.roles && (!loggedIn || switched || !current.meta.roles.includes(store.type))) {
    router.replace({name: 'PublicHome'})
  }
}

// 启动时统一引导一次会话：凭 Cookie 恢复/刷新整份用户信息（localStorage 被清但 Cookie 有效也能恢复），
// 与路由守卫、门户页共用单飞请求。未登录 401 静默清理，网络异常保留本地缓存。
onMounted(() => {
  store.bootstrapSession()
  window.addEventListener('storage', syncOtherTabs)
  window.addEventListener('focus', refreshOnActive)
  document.addEventListener('visibilitychange', refreshOnActive)
})

onBeforeUnmount(() => {
  window.removeEventListener('storage', syncOtherTabs)
  window.removeEventListener('focus', refreshOnActive)
  document.removeEventListener('visibilitychange', refreshOnActive)
})
</script>
<template>
  <el-config-provider :locale="zhCn">
    <router-view v-slot="{ Component }">
      <transition :name="transitionName">
        <component :is="Component" :key="viewKey"/>
      </transition>
    </router-view>
  </el-config-provider>
</template>


<style>
.page-slide-right-enter-active,
.page-slide-right-leave-active {
  transition: all 0.5s ease-in-out;
}


.page-slide-right-enter-from {
  opacity: 0;
  transform: translateX(20px);
}

.page-slide-right-leave-to {
  opacity: 0;
  transform: translateX(-20px);
}

/* 辅助样式：确保切换时不会因为布局闪烁 */
#app {
  /* 裁切横向溢出但不建立滚动容器：用 hidden 会让 #app 变成滚动容器，
     页面里所有 position: sticky 都会失效（文章详情的目录就踩了这个） */
  overflow-x: clip;
}
</style>