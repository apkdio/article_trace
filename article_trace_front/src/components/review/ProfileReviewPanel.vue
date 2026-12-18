<script setup>
import {onMounted, ref} from 'vue'
import {CloseBold, Refresh, Select} from '@element-plus/icons-vue'
import {listProfileApplies, reviewProfileApply} from '@/api/profile.js'
import {useReviewList} from '@/utils/useReviewList.js'
import {reviewWho, useReviewActions} from '@/utils/useReviewActions.js'
import UserCell from '@/components/UserCell.vue'
import ReviewPager from '@/components/review/ReviewPager.vue'
import {FILTER_TO_STATUS} from '@/constants/applyStatus.js'

/** 资料类型的中文名；个签要等 T20 建出 user.signature 才会出现 */
const TYPE_LABEL = {1: '昵称', 2: '个签'}

// 处置完通知外层刷新待办数（菜单角标与左侧列表共用一份计数）
const emit = defineEmits(['handled'])
const filter = ref('pending')
const {
  items,
  total,
  pageNum,
  pageSize,
  loading,
  load,
  onSizeChange,
  onCurrentChange,
  onFilterChange,
} = useReviewList(
  ({pageNum, pageSize, filter}) => listProfileApplies(FILTER_TO_STATUS[filter], pageNum, pageSize),
  {filter, businessErrorFallback: '获取失败！'}
)

onMounted(load)

const who = (row) => reviewWho(row)

const typeText = (row) => TYPE_LABEL[row.type] || '资料'

// 提交锁：慢网下连点不再发第二次审核
const {busyKey, isBusy, confirm, prompt} = useReviewActions({
  load,
  emitHandled: () => emit('handled'),
})

const approve = (row) => confirm(`approve:${row.id}`, {
  title: `通过${typeText(row)}`,
  message: `确定通过「${who(row)}」的${typeText(row)}吗？通过后立即生效，且对方 7 天内不能再改。`,
  type: 'success',
  confirmButtonText: '通过',
  successMessage: '已通过！',
}, () => reviewProfileApply(row.id, true, null))

const reject = (row) => prompt(`reject:${row.id}`, {
  title: `拒绝「${who(row)}」的${typeText(row)}`,
  message: '理由会通过站内信和邮件发给用户，请写清楚。',
  placeholder: '例如：昵称里不要留联系方式',
  successMessage: '已拒绝！',
}, (reason) => reviewProfileApply(row.id, false, reason))
</script>

<template>
  <div class="profile-review-container">
    <div class="toolbar">
      <el-radio-group v-model="filter" @change="onFilterChange">
        <el-radio-button value="pending">待审核</el-radio-button>
        <el-radio-button value="approved">已通过</el-radio-button>
        <el-radio-button value="rejected">已拒绝</el-radio-button>
        <el-radio-button value="all">全部</el-radio-button>
      </el-radio-group>
      <el-button :icon="Refresh" @click="load">刷新</el-button>
    </div>

    <el-table
        v-loading="loading"
        element-loading-text="加载审核数据..."
        :data="items"
        row-key="id"
        style="width: 100%"
    >
      <el-table-column label="类型" width="80">
        <template #default="{ row }">
          <el-tag type="info" disable-transitions>{{ typeText(row) }}</el-tag>
        </template>
      </el-table-column>

      <el-table-column label="申请人" width="180">
        <template #default="{ row }">
          <UserCell :nickname="row.nickname" :username="row.username"/>
        </template>
      </el-table-column>

      <el-table-column label="待审内容" min-width="200">
        <template #default="{ row }">
          <span class="pending-value">{{ row.pendingValue }}</span>
        </template>
      </el-table-column>

      <el-table-column prop="createTime" label="提交时间" width="170"/>

      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag v-if="row.status === 0" type="warning" disable-transitions>待审核</el-tag>
          <el-tag v-else-if="row.status === 1" type="success" disable-transitions>已通过</el-tag>
          <el-tag v-else type="danger" disable-transitions>已拒绝</el-tag>
        </template>
      </el-table-column>

      <el-table-column label="拒绝理由" min-width="180">
        <template #default="{ row }">
          <span v-if="row.rejectReason" class="reason">{{ row.rejectReason }}</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>

      <el-table-column label="操作" width="180" fixed="right">
        <template #default="{ row }">
          <template v-if="row.status === 0">
            <el-button type="success" size="small" :icon="Select" :loading="isBusy('approve:' + row.id)"
                       :disabled="busyKey != null" @click="approve(row)">通过</el-button>
            <el-button type="danger" size="small" :icon="CloseBold" :loading="isBusy('reject:' + row.id)"
                       :disabled="busyKey != null" @click="reject(row)">拒绝</el-button>
          </template>
          <span v-else class="muted">已处理</span>
        </template>
      </el-table-column>

      <template #empty>
        <el-empty :image-size="90" :description="filter === 'pending' ? '没有待审核的资料修改' : '暂无记录'"/>
      </template>
    </el-table>

    <ReviewPager :total="total" :current-page="pageNum" :page-size="pageSize"
                 @size-change="onSizeChange" @current-change="onCurrentChange"/>
  </div>
</template>

<style lang="scss" scoped>
.profile-review-container {
  display: flex;
  flex-direction: column;
  gap: 16px;

  /* 容器 gap 已负责表格到分页的间距，分页自己不再叠一层 margin */
  :deep(.review-pager) {
    margin-top: 0;
  }
}

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.pending-value {
  font-weight: 500;
  word-break: break-all;
}

.reason {
  font-size: 13px;
  color: var(--at-text-regular);
  line-height: 1.5;
}

.muted {
  color: var(--at-text-secondary);
}
</style>
