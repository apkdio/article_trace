<script setup>
import {ref, onMounted} from 'vue'
import {Search, Refresh, User, View, Calendar, Star} from '@element-plus/icons-vue'
import router from "@/router/index.js"
import cover from "@/assets/defaultCover.jpg"
import PageHeader from "@/components/PageHeader.vue"
import {getMyFavoritesService, unfavoriteArticleService} from "@/api/interaction.js"
import {formatDate} from "@/utils/date.js"
import {errorText} from "@/utils/errorText.js"
import {useActionGuard} from "@/utils/actionGuard.js"

const loading = ref(true)
const favorites = ref([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = 10
const search = ref('')
const searchType = ref(0)
// 空态要看「上次查询的关键词」，不能跟着输入框实时变：搜不到后删字不该跳成“还没有收藏”
const submittedKeyword = ref('')

const {busyKey, run} = useActionGuard()

// 竞态守卫：只有最后一次请求的响应允许落地
let requestSeq = 0

const load = async () => {
  const seq = ++requestSeq
  loading.value = true
  const keyword = search.value.trim()
  try {
    const res = await getMyFavoritesService({
      pageNum: pageNum.value,
      pageSize,
      search: keyword || undefined,
      searchType: keyword ? searchType.value : undefined
    })
    if (seq !== requestSeq) return
    submittedKeyword.value = keyword
    if (res.code === 0) {
      favorites.value = res.data.items || []
      total.value = res.data.total || 0
    } else {
      favorites.value = []
      total.value = 0
      ElMessage.error(errorText(res.message, '加载收藏失败！'))
    }
  } catch (e) {
    if (seq !== requestSeq) return
    submittedKeyword.value = keyword
    favorites.value = []
    total.value = 0
    // 401 / 403 由 request 拦截器统一提示，别连弹两条
    const status = e?.response?.status
    if (status !== 401 && status !== 403) {
      ElMessage.error('服务器响应失败！')
    }
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

const handleSearch = () => {
  pageNum.value = 1
  load()
}

const resetSearch = () => {
  search.value = ''
  searchType.value = 0
  pageNum.value = 1
  load()
}

const onCurrentChange = (num) => {
  pageNum.value = num
  load()
}

const cancelFavorite = (item) => {
  run(`cancel:${item.id}`, async () => {
    try {
      const res = await unfavoriteArticleService(item.id)
      if (res.code !== 0) {
        ElMessage.error(errorText(res.message, '取消收藏失败！'))
        return
      }
      ElMessage.success('已取消收藏')
      // 取消可能和搜索/翻页/另一标签页并发：不直接改当前数组，按当前查询条件重新拉取，总数与分页以服务端为准
      if (favorites.value.length === 1 && favorites.value[0]?.id === item.id && pageNum.value > 1) {
        pageNum.value -= 1
      }
      await load()
    } catch (e) {
      // 401 / 403 由 request 拦截器统一提示
      if (e?.response?.status !== 401 && e?.response?.status !== 403) {
        ElMessage.error('取消收藏失败，请稍后重试')
      }
    }
  })
}

onMounted(load)
</script>

<template>
  <div class="my-favorites">
    <PageHeader title="我的收藏" />

    <div class="favorites-toolbar">
      <div class="search-input-composite">
        <div class="search-type-segmented">
          <span :class="{active: String(searchType) !== '1'}" @click="searchType = 0">标题</span>
          <span :class="{active: String(searchType) === '1'}" @click="searchType = 1">作者</span>
        </div>
        <el-input v-model="search" placeholder="搜索我收藏的文章..." :prefix-icon="Search"
                  class="custom-search" clearable @keyup.enter="handleSearch" @clear="handleSearch"/>
      </div>
      <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
      <el-button :icon="Refresh" @click="resetSearch">重置</el-button>
    </div>

    <div class="favorites-body" v-loading="loading">
      <template v-if="!loading">
        <el-empty v-if="favorites.length === 0 && submittedKeyword" description="没有匹配的收藏" :image-size="100">
          <el-button type="primary" plain @click="resetSearch">清空搜索</el-button>
        </el-empty>
        <el-empty v-else-if="favorites.length === 0" description="还没有收藏的文章，去首页逛逛吧" :image-size="100">
          <el-button type="primary" plain @click="router.push({name: 'PublicHome'})">去首页看看</el-button>
        </el-empty>

        <template v-else>
          <div v-for="item in favorites" :key="item.id" class="favorite-card">
          <div class="favorite-cover">
            <router-link :to="{name: 'ArticleInfo', params: {id: item.id}}" target="_blank">
              <el-image :src="item.coverThumbSrc || cover" fit="cover"/>
            </router-link>
          </div>
          <div class="favorite-info">
            <router-link class="title-link" :to="{name: 'ArticleInfo', params: {id: item.id}}" target="_blank">
              <h3 class="title">{{ item.title }}</h3>
            </router-link>
            <div class="meta">
              <span class="category-chip">{{ item.categoryName || '未分类' }}</span>
              <span><el-icon><User/></el-icon> {{ item.createUserName }}</span>
              <span><el-icon><View/></el-icon> {{ item.views || 0 }}</span>
              <span><el-icon><Calendar/></el-icon> {{ formatDate(item.createTime) }}</span>
            </div>
            <div class="favorite-foot">
              <span class="favorite-time"><el-icon><Star/></el-icon> 收藏于 {{ item.favoriteTime }}</span>
              <div class="actions">
                <el-button link type="primary" @click="router.push({name: 'ArticleInfo', params: {id: item.id}})">查看</el-button>
                <el-button link type="danger" :disabled="busyKey != null"
                           :loading="busyKey === `cancel:${item.id}`" @click="cancelFavorite(item)">取消收藏
                </el-button>
              </div>
            </div>
          </div>
        </div>

          <div class="pagination-box">
            <el-pagination background v-model:current-page="pageNum" :page-size="pageSize"
                           layout="total, prev, pager, next" :total="total" @current-change="onCurrentChange"/>
          </div>
        </template>
      </template>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.my-favorites {
  position: relative;
  animation: fadeIn 0.5s ease-out;
  min-height: 200px;

  .favorites-toolbar {
    display: flex;
    align-items: center;
    gap: 10px;
    margin-bottom: 18px;
    flex-wrap: wrap;

    .search-input-composite {
      display: flex;
      align-items: center;
      background: var(--at-bg-tint);
      border: 1px solid var(--at-border-warm);
      border-radius: 20px;
      padding: 3px 10px 3px 4px;
      height: 36px;
      width: 340px;
      transition: all 0.2s;

      &:focus-within {
        background: var(--at-bg-card);
        border-color: var(--at-celadon);
        box-shadow: var(--at-focus-ring);
      }
    }

    .search-type-segmented {
      display: inline-flex;
      background: var(--at-segmented-bg);
      border-radius: 16px;
      padding: 2px;
      margin-right: 4px;
      flex-shrink: 0;

      span {
        font-size: 12px;
        padding: 3px 10px;
        border-radius: 14px;
        color: var(--at-text-regular);
        cursor: pointer;
        user-select: none;
        transition: all 0.18s;
        line-height: 1.25;

        &.active {
          background: var(--at-bg-card);
          color: var(--at-celadon);
          font-weight: 600;
          box-shadow: var(--at-segmented-shadow);
        }
      }
    }

    .custom-search {
      flex: 1;

      :deep(.el-input__wrapper) {
        border-radius: 20px;
        background-color: transparent !important;
        box-shadow: none !important;
        padding: 0 6px;
      }
    }
  }

  .favorites-body {
    position: relative;
    min-height: 240px;
  }

  .favorite-card {
    display: flex;
    padding: 18px 0;
    border-bottom: 1px solid var(--at-divider-warm);

    .favorite-cover {
      width: 160px;
      height: 106px;
      flex-shrink: 0;
      margin-right: 18px;
      padding: 3px;
      border: 1px solid var(--at-border-warm);
      border-radius: 8px;
      background: var(--at-bg-card);

      .el-image {
        border-radius: 6px;
        width: 100%;
        height: 100%;
      }
    }

    .favorite-info {
      flex: 1;
      min-width: 0;
      display: flex;
      flex-direction: column;

      .title-link {
        text-decoration: none;
      }

      .title {
        margin: 0 0 10px;
        font-size: 18px;
        color: var(--at-text-main);
        cursor: pointer;
        transition: color 0.2s;

        &:hover {
          color: var(--at-celadon);
        }
      }

      .meta {
        display: flex;
        align-items: center;
        flex-wrap: wrap;
        gap: 14px;
        color: var(--at-text-secondary);
        font-size: 13px;

        span {
          display: inline-flex;
          align-items: center;
          gap: 4px;
        }
      }

      .favorite-foot {
        margin-top: auto;
        padding-top: 10px;
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: 12px;

        .favorite-time {
          display: inline-flex;
          align-items: center;
          gap: 4px;
          color: var(--at-text-secondary);
          font-size: 12.5px;
        }

        .actions {
          display: flex;
          align-items: center;
          gap: 8px;
        }
      }
    }
  }

  .pagination-box {
    padding-top: 22px;
    display: flex;
    justify-content: flex-end;
  }
}

@media (max-width: 768px) {
  .my-favorites {
    .favorites-toolbar .search-input-composite {
      width: 100%;
    }

    .favorite-card {
      .favorite-cover {
        width: 110px;
        height: 76px;
        margin-right: 12px;
      }

      .favorite-info .favorite-foot {
        flex-direction: column;
        align-items: flex-start;
        gap: 6px;
      }
    }
  }
}
</style>
