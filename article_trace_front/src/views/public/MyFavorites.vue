<script setup>
import {ref, onMounted} from 'vue'
import {Search, Refresh, User, View, Calendar, Star, Reading, Delete} from '@element-plus/icons-vue'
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

const openArticle = (id) => {
  const href = router.resolve({name: 'ArticleInfo', params: {id}}).href
  window.open(href, '_blank')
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
    <PageHeader title="我的收藏"/>

    <div class="favorites-toolbar">
      <div class="toolbar-left">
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
      <span v-if="!loading && total > 0" class="favorites-total">共 <b>{{ total }}</b> 篇收藏</span>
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
          <div class="favorites-grid">
            <div v-for="item in favorites" :key="item.id" class="favorite-card">
              <div class="favorite-cover">
                <router-link :to="{name: 'ArticleInfo', params: {id: item.id}}" target="_blank">
                  <el-image :src="item.coverThumbSrc || cover" fit="cover"/>
                </router-link>
              </div>
              <div class="favorite-info">
                <div class="card-top">
                  <span class="category-chip" :class="{'is-uncategorized': !item.categoryName}">
                    {{ item.categoryName || '未分类' }}
                  </span>
                  <div class="card-stats">
                    <span class="stat-item" title="阅读"><el-icon><View/></el-icon>{{ item.views || 0 }}</span>
                    <span class="stat-item" title="点赞">
                      <el-icon>
                        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
                             stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                          <path d="M7 10v12H4a1 1 0 0 1-1-1v-10a1 1 0 0 1 1-1h3z"/>
                          <path d="M7 10l4.2-6.6a1.6 1.6 0 0 1 2.9.9V9h4.6a2 2 0 0 1 2 2.4l-1.3 7.6A2 2 0 0 1 17.4 21H7"/>
                        </svg>
                      </el-icon>{{ item.likeCount ?? 0 }}
                    </span>
                    <span class="stat-item" title="收藏"><el-icon><Star/></el-icon>{{ item.favoriteCount ?? 0 }}</span>
                  </div>
                </div>

                <router-link class="title-link" :to="{name: 'ArticleInfo', params: {id: item.id}}" target="_blank">
                  <h3 class="title" :title="item.title">{{ item.title }}</h3>
                </router-link>

                <div class="meta">
                  <span><el-icon><User/></el-icon> {{ item.createUserName }}</span>
                  <span><el-icon><Calendar/></el-icon> {{ formatDate(item.createTime) }}</span>
                </div>

                <div class="favorite-foot">
                  <span class="favorite-time" :title="item.favoriteTime">
                    <el-icon><Star/></el-icon> {{ formatDate(item.favoriteTime) }} 收藏
                  </span>
                  <div class="actions">
                    <el-button size="small" round class="fav-action-btn read-btn" :icon="Reading"
                               @click="openArticle(item.id)">阅读</el-button>
                    <el-button size="small" round class="fav-action-btn remove-btn" :icon="Delete"
                               :disabled="busyKey != null" :loading="busyKey === `cancel:${item.id}`"
                               @click="cancelFavorite(item)">取消</el-button>
                  </div>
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
    justify-content: space-between;
    gap: 12px;
    margin-bottom: 20px;
    padding: 12px 16px;
    background: var(--at-bg-stat);
    border: 1px solid var(--at-divider-warm);
    border-radius: 10px;
    flex-wrap: wrap;

    .toolbar-left {
      display: flex;
      align-items: center;
      gap: 10px;
      flex: 1;
      min-width: 0;
      flex-wrap: wrap;
    }

    .favorites-total {
      font-size: 13px;
      color: var(--at-text-secondary);
      white-space: nowrap;

      b {
        color: var(--at-celadon);
        font-weight: 600;
      }
    }

    .search-input-composite {
      display: flex;
      align-items: center;
      background: var(--at-bg-card);
      border: 1px solid var(--at-border-warm);
      border-radius: 20px;
      padding: 3px 10px 3px 4px;
      height: 36px;
      flex: 1;
      min-width: 220px;
      max-width: 360px;
      transition: all 0.2s;

      &:focus-within {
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
      min-width: 0;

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

  /* 双列精致横卡：pageSize=10 刚好 5 行满格，消除单列大片留白与局部拥挤 */
  .favorites-grid {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 16px;
  }

  .favorite-card {
    display: flex;
    padding: 16px;
    border: 1px solid var(--at-border-warm);
    border-radius: 10px;
    background: var(--at-bg-card);
    transition: border-color 0.2s, box-shadow 0.2s, transform 0.2s;

    &:hover {
      border-color: var(--at-celadon);
      box-shadow: var(--at-shadow-card);
      transform: translateY(-1px);

      .favorite-cover :deep(img) {
        transform: scale(1.04);
        filter: none;
      }
    }

    .favorite-cover {
      width: 168px;
      height: 112px;
      flex-shrink: 0;
      margin-right: 16px;
      padding: 3px;
      border: 1px solid var(--at-border-warm);
      border-radius: 8px;
      background: var(--at-bg-card);
      overflow: hidden;

      a {
        display: block;
        width: 100%;
        height: 100%;
        overflow: hidden;
        border-radius: 6px;
      }

      .el-image {
        width: 100%;
        height: 100%;

        :deep(img) {
          filter: var(--at-img-filter);
          transition: transform 0.3s ease, filter 0.25s ease;
        }
      }
    }

    .favorite-info {
      flex: 1;
      min-width: 0;
      display: flex;
      flex-direction: column;

      .card-top {
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: 8px;

        .category-chip {
          cursor: default;

          &:hover {
            background-color: var(--at-celadon-tag-bg);
            border-color: var(--at-celadon-tag-border);
            color: var(--at-celadon-dark);
          }

          &.is-uncategorized:hover {
            background-color: #fcf4e4;
            border-color: #f0dfc0;
            color: #b7791f;
          }
        }

        .card-stats {
          display: inline-flex;
          align-items: center;
          gap: 8px;
          flex-shrink: 0;

          .stat-item {
            display: inline-flex;
            align-items: center;
            gap: 3px;
            font-size: 12.5px;
            color: var(--at-text-secondary);
            white-space: nowrap;
          }
        }
      }

      .title-link {
        text-decoration: none;
      }

      .title {
        margin: 10px 0 8px;
        font-size: 16px;
        font-weight: 600;
        line-height: 1.45;
        color: var(--at-text-main);
        cursor: pointer;
        transition: color 0.2s;
        display: -webkit-box;
        -webkit-box-orient: vertical;
        -webkit-line-clamp: 2;
        overflow: hidden;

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
        font-size: 12.5px;

        span {
          display: inline-flex;
          align-items: center;
          gap: 4px;
        }
      }

      .favorite-foot {
        margin-top: auto;
        padding-top: 10px;
        border-top: 1px dashed var(--at-divider-warm);
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: 10px;

        .favorite-time {
          display: inline-flex;
          align-items: center;
          gap: 4px;
          color: var(--at-text-secondary);
          font-size: 12px;
          white-space: nowrap;
        }

        .actions {
          display: flex;
          align-items: center;
          gap: 6px;
          flex-shrink: 0;

          .fav-action-btn {
            height: 26px;
            padding: 0 10px;
            font-size: 12px;
            background: var(--at-bg-stat);
            border-color: var(--at-border-warm);
            color: var(--at-text-regular);
            transition: all 0.18s;

            & + .fav-action-btn {
              margin-left: 0;
            }
          }

          .read-btn:hover:not(.is-disabled) {
            color: var(--at-celadon);
            border-color: var(--at-celadon);
            background: var(--at-celadon-tag-bg);
          }

          /* 取消收藏平时保持淡雅次要灰，悬停才转警示红，避免整页全是红字 */
          .remove-btn:hover:not(.is-disabled) {
            color: var(--el-color-danger);
            border-color: var(--el-color-danger-light-5);
            background: var(--el-color-danger-light-9);
          }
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

@media (max-width: 1120px) {
  .my-favorites .favorites-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 768px) {
  .my-favorites {
    .favorites-toolbar {
      padding: 10px 12px;

      .search-input-composite {
        width: 100%;
        max-width: none;
      }
    }

    .favorite-card {
      padding: 12px;

      .favorite-cover {
        width: 112px;
        height: 76px;
        margin-right: 12px;
      }

      .favorite-info .favorite-foot {
        flex-wrap: wrap;
        gap: 8px;
      }
    }
  }
}
</style>
