<script setup>
import {onMounted} from 'vue'
import {CloseBold, Select} from '@element-plus/icons-vue'
import {listApplies, reviewApply} from '@/api/apply.js'
import {useReviewList} from '@/utils/useReviewList.js'
import {reviewWho, useReviewActions} from '@/utils/useReviewActions.js'
import UserCell from '@/components/UserCell.vue'
import ReviewPager from '@/components/review/ReviewPager.vue'
import {APPLY_STATUS} from '@/constants/applyStatus.js'

/**
 * 审核中心 · 作者申请面板。
 *
 * 这段原先藏在「账号管理」页里——站长要审申请得先想到去那儿翻。
 * 接口不变：`/applyAuthor/manage/list` 与 `PATCH /applyAuthor/manage/review/{id}`。
 */
// 处置完通知外层刷新待办数
const emit = defineEmits(['handled'])
const {
  items,
  total,
  pageNum,
  pageSize,
  loading,
  load,
  onSizeChange,
  onCurrentChange,
} = useReviewList(
  ({pageNum, pageSize}) => listApplies(APPLY_STATUS.PENDING, pageNum, pageSize),
  {clearOnBusinessError: true, businessErrorFallback: '待审作者申请加载失败！'}
)

onMounted(load)

const who = (row) => reviewWho(row)

// 提交锁：慢网下连点不再发第二次审核
const {busyKey, isBusy, confirm, prompt} = useReviewActions({
  load,
  emitHandled: () => emit('handled'),
})

const approve = (row) => confirm(`approve:${row.id}`, {
  title: '通过申请',
  message: `通过「${who(row)}」的作者申请？通过后对方立即获得发文权限，并被要求重新登录。`,
  type: 'success',
  confirmButtonText: '通过',
  successMessage: '已通过！',
}, () => reviewApply(row.id, true, null))

const reject = (row) => prompt(`reject:${row.id}`, {
  title: `拒绝「${who(row)}」的申请`,
  message: '拒绝理由会随站内信发给申请人，请写清楚。',
  placeholder: '例如：申请理由过于简略，请补充你想写哪类文章',
  successMessage: '已拒绝！',
}, (reason) => reviewApply(row.id, false, reason))

defineExpose({load})
</script>

<template>
  <div class="review-panel">
    <div class="panel-toolbar">
      <span class="panel-count">待审 {{ total }} 人</span>
      <el-button size="small" @click="load">刷新</el-button>
    </div>

    <el-table v-loading="loading" :data="items" row-key="id" style="width: 100%">
      <el-table-column label="申请人" width="220">
        <template #default="{ row }">
          <UserCell :nickname="row.nickname" :username="row.username"/>
        </template>
      </el-table-column>
      <el-table-column label="申请理由" min-width="260">
        <template #default="{ row }">
          <span class="reason">{{ row.reason || '（未填写）' }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="createTime" label="提交时间" width="180"/>
      <el-table-column label="操作" width="180" fixed="right">
        <template #default="{ row }">
          <el-button type="success" size="small" :icon="Select" :loading="isBusy('approve:' + row.id)"
                     :disabled="busyKey != null" @click="approve(row)">通过</el-button>
          <el-button type="danger" size="small" :icon="CloseBold" :loading="isBusy('reject:' + row.id)"
                     :disabled="busyKey != null" @click="reject(row)">拒绝</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty :image-size="90" description="没有待审的作者申请"/>
      </template>
    </el-table>

    <ReviewPager :total="total" :current-page="pageNum" :page-size="pageSize"
                 @size-change="onSizeChange" @current-change="onCurrentChange"/>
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

  .reason {
    word-break: break-all;
  }
}
</style>
