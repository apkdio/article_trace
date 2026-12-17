<script setup>
import {onBeforeUnmount, onMounted, ref, nextTick, watch} from 'vue'
import {ElMessage, ElMessageBox} from 'element-plus'
import {CloseBold, Select} from '@element-plus/icons-vue'
import {errorText} from '@/utils/errorText.js'
import {notifyApiError} from '@/utils/requestError.js'
import {renderMathIn} from '@/utils/mathRender.js'
import {
  acquireArticleReviewLockService,
  assessArticleService,
  getArticleVersionsService,
  getArticleWithConditionsMaster,
  releaseArticleReviewLockService
} from '@/api/article.js'
import {startVersionWatch} from '@/utils/versionWatch.js'
import {useActionGuard} from '@/utils/actionGuard.js'
import SessionExpiryChip from '@/components/SessionExpiryChip.vue'
import {ARTICLE_STATE} from '@/constants/articleState.js'

/*
 * 审核中心 · 待审文章面板。
 */

const loading = ref(false)
// 处置完通知外层刷新待办数（否则角标要等下一次拉取才掉）
const emit = defineEmits(['handled'])
const items = ref([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const previewVisible = ref(false)
const previewRow = ref({})
const previewContentRef = ref()

// 通过 / 驳回的提交锁：慢网下连点不再发第二次审核
const {busyKey, isBusy, run} = useActionGuard()

// 列表加载后作者又改过稿：轮询发现版本变化就标出来并禁用这一行的审核，避免白审
const stale = ref({})
let stopVersionWatch = null

// 当前占着哪篇文章的审核（后端 TTL 10 分钟）：同一时间只让一个站长审同一篇
const lockedId = ref(null)
const lockReview = async (id) => {
  if (lockedId.value === id) return true
  if (lockedId.value != null) await releaseLock()
  try {
    const res = await acquireArticleReviewLockService(id)
    if (res.code === 0) {
      lockedId.value = id
      return true
    }
    ElMessage.error(errorText(res.message, '当前文章审核工作已有其他审核介入'))
    return false
  } catch (err) {
    notifyApiError(err, '无法进入审核，请稍后重试')
    return false
  }
}
const releaseLock = async () => {
  const id = lockedId.value
  if (id == null) return
  lockedId.value = null
  try {
    await releaseArticleReviewLockService(id)
  } catch {
    // 释放失败不要紧：靠 TTL 自然过期
  }
}

watch(previewVisible, (visible) => {
  if (!visible) releaseLock()
})

const load = async () => {
  loading.value = true
  try {
    const res = await getArticleWithConditionsMaster({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      state: ARTICLE_STATE.PENDING,
      searchType: 0
    })
    if (res.code === 0) {
      items.value = res.data?.items || []
      total.value = res.data?.total || 0
      stale.value = {}
    } else {
      items.value = []
      total.value = 0
      // 后端出错时 message 可能是对象（GlobalExceptionHandler 包成 {error:…}）；
      // 以前这里静默清空，页面看上去只是“没有待审”，排查时无从下手
      ElMessage.error(errorText(res.message, '待审列表加载失败！'))
    }
  } catch (err) {
    notifyApiError(err, '待审列表加载失败！')
  } finally {
    loading.value = false
  }
}

const checkVersions = async () => {
  const rows = items.value.filter(row => row.id != null)
  if (!rows.length) return
  const res = await getArticleVersionsService(rows.map(row => row.id))
  if (res.code !== 0 || !Array.isArray(res.data)) return
  const latest = new Map(res.data.map(item => [item.id, item]))
  const next = {...stale.value}
  let changed = false
  rows.forEach(row => {
    const current = latest.get(row.id)
    if (current && row.version != null && current.version !== row.version) {
      // 存下最新状态：state 变了是多审核（被别的站长处理），没变是作者又改了稿
      next[row.id] = current.state
      changed = true
    }
  })
  if (changed) {
    stale.value = next
    ElMessage.warning('有待审文章在你查看后被修改或处理，请刷新列表')
  }
}

onMounted(() => {
  load()
  stopVersionWatch = startVersionWatch(checkVersions)
})
onBeforeUnmount(() => {
  if (stopVersionWatch) stopVersionWatch()
  releaseLock()
})

const onCurrentChange = (num) => {
  pageNum.value = num
  load()
}
const onSizeChange = (size) => {
  pageSize.value = size
  pageNum.value = 1
  load()
}

const openPreview = async (row) => {
  // 已失效的行只看不占（审核按钮本来也禁用了）
  if (stale.value[row.id] == null && !(await lockReview(row.id))) return
  previewRow.value = row
  previewVisible.value = true
  await nextTick()
  renderMathIn(previewContentRef.value)
}

/** 通过：直接确认 */
const approve = (row) => run(`approve:${row.id}`, async () => {
  if (stale.value[row.id] != null) {
    ElMessage.warning(stale.value[row.id] === ARTICLE_STATE.PENDING ? '这篇文章刚被作者改过，请先刷新列表' : '这篇文章已被其他站长处理，请刷新列表')
    return
  }
  if (!(await lockReview(row.id))) return
  try {
    await ElMessageBox.confirm(
        `通过「${row.title}」并立即对外发布？`,
        '通过审核',
        {type: 'success', confirmButtonText: '通过', cancelButtonText: '取消', center: true}
    )
  } catch (action) {
    await releaseLock()
    if (action === 'cancel') ElMessage.info('已取消！')
    return
  }
  try {
    const res = await assessArticleService(row.id, ARTICLE_STATE.PUBLISHED, undefined, row.version)
    if (res.code === 0) {
      ElMessage.success('已通过！')
      await load()
      emit('handled')
    } else {
      ElMessage.error(errorText(res.message, '操作失败！'))
    }
  } catch (err) {
    notifyApiError(err, '操作失败！')
  } finally {
    await releaseLock()
  }
})

/** 驳回：必须写理由，理由会展示给作者（作者改完可重投） */
const reject = (row) => run(`reject:${row.id}`, async () => {
  if (stale.value[row.id] != null) {
    ElMessage.warning(stale.value[row.id] === ARTICLE_STATE.PENDING ? '这篇文章刚被作者改过，请先刷新列表' : '这篇文章已被其他站长处理，请刷新列表')
    return
  }
  if (!(await lockReview(row.id))) return
  let value
  try {
    ({value} = await ElMessageBox.prompt(
        `驳回「${row.title}」？理由会展示给作者，作者可修改后重新投稿。`,
        '驳回文章',
        {
          confirmButtonText: '提交驳回',
          cancelButtonText: '取消',
          inputType: 'textarea',
          inputPlaceholder: '例如：第三节引用缺少出处，请补充后再投',
          inputValidator: (v) => (v && v.trim().length > 0) || '驳回理由不能为空',
          center: true,
        }
    ))
  } catch (action) {
    await releaseLock()
    if (action === 'cancel') ElMessage.info('已取消！')
    return
  }
  try {
    const res = await assessArticleService(row.id, ARTICLE_STATE.REJECTED, value.trim(), row.version)
    if (res.code === 0) {
      ElMessage.success('已驳回！')
      await load()
      emit('handled')
    } else {
      ElMessage.error(errorText(res.message, '操作失败！'))
    }
  } catch (err) {
    notifyApiError(err, '操作失败！')
  } finally {
    await releaseLock()
  }
})

// 容器在切回本面板时可以重新拉一次
defineExpose({load})
</script>

<template>
  <div class="review-panel">
    <div class="panel-toolbar">
      <span class="panel-count">待审 {{ total }} 篇</span>
      <el-button size="small" @click="load">刷新</el-button>
    </div>

    <el-table v-loading="loading" :data="items" row-key="id" style="width: 100%">
      <el-table-column label="标题" min-width="220">
        <template #default="{ row }">
          <el-button link type="primary" @click="openPreview(row)">{{ row.title }}</el-button>
          <el-tag v-if="stale[row.id] != null" size="small" type="warning" disable-transitions
                  class="hit-tag">{{ stale[row.id] === ARTICLE_STATE.PENDING ? '作者刚改过' : '已被处理' }}
          </el-tag>
          <el-tag v-if="row.sensitiveHit" size="small" type="danger" disable-transitions
                  class="hit-tag">命中违禁词
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="作者" width="160">
        <template #default="{ row }">{{ row.createUserName || '—' }}</template>
      </el-table-column>
      <el-table-column label="分类" width="140">
        <template #default="{ row }">{{ row.categoryName || '未分类' }}</template>
      </el-table-column>
      <el-table-column prop="updateTime" label="最后修改" width="170">
        <template #default="{ row }">{{ row.updateTime || row.createTime }}</template>
      </el-table-column>
      <!-- 只留「通过 / 驳回」：预览走标题那一下（标题本来就是可点的），
           三个按钮在 200px 里放不下，「驳回」会被挤到第二行 -->
      <el-table-column label="操作" width="180" fixed="right">
        <template #default="{ row }">
          <el-button type="success" size="small" :icon="Select"
                     :loading="isBusy('approve:' + row.id)"
                     :disabled="stale[row.id] != null || busyKey != null"
                     @click="approve(row)">通过</el-button>
          <el-button type="danger" size="small" :icon="CloseBold"
                     :loading="isBusy('reject:' + row.id)"
                     :disabled="stale[row.id] != null || busyKey != null"
                     @click="reject(row)">驳回</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty :image-size="90" description="没有待审文章"/>
      </template>
    </el-table>

    <el-pagination
        class="pager"
        background
        layout="total, sizes, prev, pager, next"
        :total="total"
        :current-page="pageNum"
        :page-size="pageSize"
        :page-sizes="[10, 20, 50]"
        @size-change="onSizeChange"
        @current-change="onCurrentChange"
    />

    <el-dialog v-model="previewVisible" :title="previewRow.title" width="720px" append-to-body>
      <div class="preview-meta">
        <span>作者：{{ previewRow.createUserName || '—' }}</span>
        <span>分类：{{ previewRow.categoryName || '未分类' }}</span>
        <!-- 长稿审阅可能超过 10 分钟，把剩余登录时间放在弹窗内，避免过期后审核动作失败 -->
        <SessionExpiryChip/>
      </div>
      <el-alert v-if="previewRow.sensitiveHit" type="warning" :closable="false" show-icon class="preview-alert"
                :title="'命中违禁词' + (previewRow.sensitiveWords ? '：' + previewRow.sensitiveWords : '')"/>
      <el-alert v-if="stale[previewRow.id] != null" type="error" :closable="false" show-icon class="preview-alert"
                title="这篇文章在你打开预览后已被修改或处理，请关闭后刷新列表再操作"/>
      <div ref="previewContentRef" class="preview-content article-body" v-html="previewRow.content"></div>
    </el-dialog>
  </div>
</template>

<style lang="scss" scoped>
.review-panel {
  .panel-toolbar {
    display: flex;
    justify-content: space-between;
    align-items: center;
    margin-bottom: 12px;

    .panel-count {
      font-size: 13px;
      color: var(--at-text-secondary);
    }
  }

  .hit-tag {
    margin-left: 6px;
  }

  .pager {
    margin-top: 16px;
    justify-content: flex-end;
  }

  .preview-meta {
    display: flex;
    gap: 20px;
    font-size: 13px;
    color: var(--at-text-secondary);
    margin-bottom: 10px;
  }

  .preview-alert {
    margin-bottom: 10px;
  }

  .preview-content {
    max-height: 50vh;
    overflow: auto;

    // 与文章详情页同一套约束，内联图片不撑破弹窗
    :deep(img) {
      max-width: 100%;
      height: auto;
      display: block;
      margin: 16px auto;
    }
  }
}
</style>
