<script setup>
/**
 * 登录剩余时间提示：剩余 10 分钟内出现，避免写长文/审长稿时错过会话到期。
 * 只做展示，不做跳转——到期后的兜底是「本地草稿 + 登录后回跳」。
 */
import {computed, onMounted, onUnmounted, ref} from 'vue'
import {Timer} from '@element-plus/icons-vue'
import {sessionStore} from '@/stores/session.js'

const session = sessionStore()
const now = ref(Date.now())
let timer = null

onMounted(() => {
    // 分钟级展示，15 秒刷新一次足够
    timer = setInterval(() => {
        now.value = Date.now()
    }, 15000)
})
onUnmounted(() => {
    if (timer) clearInterval(timer)
})

const remainingMs = computed(() => session.expiresAt > 0 ? session.expiresAt - now.value : 0)
const visible = computed(() => remainingMs.value > 0 && remainingMs.value <= 10 * 60 * 1000)
const minutes = computed(() => Math.max(1, Math.ceil(remainingMs.value / 60000)))
const urgent = computed(() => remainingMs.value <= 3 * 60 * 1000)
</script>

<template>
  <span
      v-if="visible"
      class="session-chip"
      :class="{'is-urgent': urgent}"
      title="到期后未提交的内容会存为本地草稿，重新登录后可恢复"
  >
    <el-icon><Timer/></el-icon>
    登录剩余 {{ minutes }} 分钟
  </span>
</template>

<style scoped>
.session-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 1px 8px;
  border-radius: 999px;
  border: 1px solid var(--at-border-warm);
  background: var(--at-bg-stat);
  color: var(--at-text-secondary);
  font-size: 12px;
  line-height: 1.7;
  white-space: nowrap;
}

.session-chip.is-urgent {
  color: var(--el-color-warning);
  border-color: var(--el-color-warning-light-5, #f3d19e);
}
</style>
