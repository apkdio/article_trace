<script setup>
import {computed, onMounted, ref} from 'vue'
import {View, User, Timer} from '@element-plus/icons-vue'
import {userInfoStore} from "@/stores/userInfo.js";
import cover from "@/assets/defaultCover.jpg"
import {getPublicArticlesService} from "@/api/article.js";
import {publicDataStore} from "@/stores/publicData.js";
import {searchConditions} from "@/stores/searchConditions.js";
import AgentChat from "@/components/AgentChat.vue";
import PublicLayout from "@/components/PublicLayout.vue";
import AppPagination from "@/components/AppPagination.vue";
import {formatDate} from "@/utils/date.js";
import TopArticlesList from "@/components/TopArticlesList.vue";
import AuthorCard from "@/components/AuthorCard.vue";
import {getSiteFeatures} from "@/api/site.js";
import {notifyApiError} from "@/utils/requestError.js";
import {useRequestSeq} from "@/utils/useRequestSeq.js";

const loading = ref(true)
const topArticleLoading = ref(true)
const pageSize = ref(10)
const pageNum = ref(1)
const total = ref()
const masterInfo = computed(() => publicData.masterInfo)
const masterLoading = ref(true)

const searchCondition = ref({
  categoryId: null,
  search: null,
  searchType: 0,
  nickName: null,
  pageNum: null,
  pageSize: null
})
// 模拟数据
const articleList = ref([])

const publicData = publicDataStore()
const topArticles = computed(() => publicData.hotArticles)

// 站名与 logo 由后端开关决定：线上做个人备案时页头不露 logo、站名换成备案名，
// 避免与备案信息看起来不一致。本地不配就是原样（文迹 + 显 logo）
const siteName = ref('文迹')
const logoEnabled = ref(true)

const loadSiteFeatures = async () => {
  try {
    const features = await getSiteFeatures()
    siteName.value = features.displayName
    logoEnabled.value = features.logoEnabled
    document.title = `${siteName.value} - 在这里，每一份文章都有价值！`
  } catch (e) {
    // 站点配置只影响站名与 logo，失败时沿用默认值
  }
}

onMounted(() => {
  // 各模块独立加载、各自撤遮罩；会话引导与 App 共用同一次请求（单飞去重）
  userInfoStore().bootstrapSession()
  loadSiteFeatures()
  getTopArticles()
  getArticles()
  getMasterInfo()
})

const getMasterInfo = async () => {
  try {
    await publicData.loadMasterInfo()
  } catch (err) {
    notifyApiError(err, "获取站长信息失败！")
  } finally {
    masterLoading.value = false
  }
}
/** 竞态守卫：只有「最后一次」请求的响应允许落地，迟到的旧响应直接丢弃 */
const {next: nextListSeq, isLatest: isLatestList} = useRequestSeq()

const getArticles = async () => {
  const seq = nextListSeq()
  loading.value = true
  searchCondition.value.pageNum = pageNum.value
  searchCondition.value.pageSize = pageSize.value
  if (searchConditions().state !== 0) {
    searchCondition.value.search = searchConditions().searchCondition.search
    searchCondition.value.searchType = searchConditions().searchCondition.searchType
    searchCondition.value.nickName = searchConditions().searchCondition.nickName
    searchCondition.value.categoryId = searchConditions().searchCondition.categoryId
  }
  searchConditions().clear()
  try {
    const data = await getPublicArticlesService(searchCondition.value)
    if (!isLatestList(seq)) return
    if (data.code === 0) {
      articleList.value = data.data.items
      total.value = data.data.total
    } else {
      articleList.value = []
      total.value = 0
    }
  } catch (e) {
    if (!isLatestList(seq)) return
    articleList.value = []
    total.value = 0
    notifyApiError(e, "服务器响应失败！")
  } finally {
    if (isLatestList(seq)) loading.value = false
  }
}

const searchArticles = () => {
  pageNum.value = 1
  searchCondition.value.search = (searchCondition.value.search || '').trim()
  getArticles()
}

const getTopArticles = async () => {
  try {
    await publicData.loadHotArticles()
  } catch (e) {
    notifyApiError(e, "获取热门文章失败！")
  } finally {
    topArticleLoading.value = false
  }
}


const onCurrentChange = (num) => {
  pageNum.value = num
  getArticles()

  setTimeout(() => {
    window.scrollTo({
      top: 0,
      behavior: 'smooth'
    });
  }, 100)
}

const clearInf = () => {
  searchCondition.value = {
    categoryId: null,
    search: null,
    searchType: 0,
    nickName: null,
    pageNum: null,
    pageSize: null
  }
  pageNum.value = 1
  getArticles()
}
const searchArticleInCategory = (categoryId) => {
  if (categoryId == null) categoryId = -1
  searchCondition.value = {
    categoryId: categoryId,
    search: null,
    searchType: 0,
    nickName: null,
    pageNum: null,
    pageSize: null
  }
  pageNum.value = 1
  getArticles()
  setTimeout(() => {
    window.scrollTo({
      top: 0,
      behavior: 'smooth'
    });
  }, 100)
}
const searchArticleInWriter = (nickName) => {
  searchCondition.value = {
    categoryId: null,
    search: null,
    searchType: 0,
    nickName: nickName,
    pageNum: null,
    pageSize: null
  }
  pageNum.value = 1
  getArticles()
  setTimeout(() => {
    window.scrollTo({
      top: 0,
      behavior: 'smooth'
    });
  }, 100)
}


</script>
<template>
  <div class="front-layout">
    <PublicLayout v-model:search="searchCondition.search" v-model:search-type="searchCondition.searchType"
                  :logo-enabled="logoEnabled" :site-name="siteName" show-reset
                  @search="searchArticles" @reset="clearInf">
      <el-container class="main-wrapper">
        <el-main class="article-container" v-loading="loading" element-loading-text="正在加载文章...">
          <div class="content-card-wrapper">
            <span v-if="searchCondition.categoryId"
                  class="category-info">当前分类：{{
                articleList[0]?.categoryName ? articleList[0].categoryName : "未分类"
              }}</span>
            <span v-if="searchCondition.nickName"
                  class="category-info">作者：{{
                articleList[0]?.createUserName ? articleList[0].createUserName : "unknown"
              }}</span>
            <el-empty v-if="articleList.length === 0" description="暂未发现符合条件的文章" :image-size="100"/>
            <div v-for="item in articleList" :key="item.id" class="article-card">
              <div class="article-cover">
                <router-link style="text-decoration: none;" target="_blank"
                             :to="{name: 'ArticleInfo', params: {id: item.id}}">
                  <el-image :src="item.coverThumbSrc!==null?item.coverThumbSrc:cover" fit="cover"/>
                </router-link>
              </div>
              <div class="article-info">
                <router-link style="text-decoration: none" target="_blank"
                             :to="{name: 'ArticleInfo', params: {id: item.id}}">
                  <h2 class="title">{{ item.title }}</h2>
                </router-link>
                <p class="summary">{{ item.content }}</p>
                <div class="meta">
                  <span v-if="item.categoryName !== null" class="category-chip"
                        @click="searchArticleInCategory(item.categoryId)">{{ item.categoryName }}</span>
                  <span v-else class="category-chip is-uncategorized">未分类</span>
                  <span @click="searchArticleInWriter(item.createUserName)" class="article-writer">
                    <el-icon><User/></el-icon> {{ item.createUserName }}</span>
                  <span><el-icon><View/></el-icon> {{ item.views ? item.views : 0 }}</span>
                  <span>
                    <el-icon><Timer/></el-icon>
                    <!-- 与列表排序一致（按发布时间）：显示 updateTime 会让顺序看着是坏的 -->
                    {{ formatDate(item.createTime) }}</span>
                </div>
              </div>
            </div>

            <div class="pagination-box">
              <AppPagination
                  background
                  v-model:current-page="pageNum"
                  v-model:page-size="pageSize"
                  layout="prev, pager, next"
                  :total="total"
                  @current-change="onCurrentChange"
              />
            </div>
          </div>
        </el-main>


        <el-aside width="320px" class="right-sidebar">
          <AuthorCard :info="masterInfo" :loading="masterLoading" default-name="文迹站长" contact-prefix="邮箱："
                      header-bg="linear-gradient(135deg, #2b7a78 0%, #3a6073 100%)">
            <template #role>
              <el-tag size="small" type="danger" disable-transitions>本站负责人</el-tag>
            </template>
          </AuthorCard>
          <TopArticlesList :articles="topArticles" :loading="topArticleLoading"/>
        </el-aside>
      </el-container>
    </PublicLayout>
    <!-- 放在 .front-layout 里面：组件必须是单根，否则页面级 <transition> 不生效 -->
    <AgentChat/>
  </div>
</template>

<style lang="scss" scoped>
.front-layout {
  min-height: 100vh;
  background-color: var(--at-bg-page);

  .main-wrapper {
    margin-top: 100px;
    gap: 20px;
    align-items: flex-start;
  }

  // 左侧文章区
  .article-container {
    padding: 0;

    .content-card-wrapper {
      background: var(--at-bg-card);
      border-radius: 12px;
      padding: 24px;
      min-height: 656px;
      display: flex;
      flex-direction: column;
      border: 1px solid var(--at-border-warm);
      box-shadow: 0 2px 12px rgba(44, 42, 38, 0.03);
    }

    .article-card {
      display: flex;
      padding: 20px 0;
      border-bottom: 1px solid var(--at-divider-warm);
      transition: all 0.3s;


      .article-info {
        flex: 1;

        .title {
          margin: 0 0 10px 0;
          font-size: 20px;
          color: var(--at-text-main);
          cursor: pointer;
          text-decoration: none;
          transition: color 0.2s;

          &:hover {
            color: var(--at-celadon);
          }
        }

        .summary {
          color: var(--at-text-regular);
          font-size: 14px;
          line-height: 1.6;
          margin-bottom: 15px;
          min-height: 45px;
        }

        .meta {
          display: flex;
          align-items: center;
          gap: 15px;
          color: var(--at-text-secondary);
          font-size: 13px;

          .el-icon {
            vertical-align: middle;
            margin-right: 4px;
          }
        }
      }

      .article-cover {
        width: 180px;
        height: 120px;
        border: 1px solid var(--at-border-warm);
        border-radius: 8px;
        margin-right: 20px;
        padding: 3px;
        background: var(--at-bg-card);

        .el-image {
          border-radius: 6px;
          width: 100%;
          height: 100%;

          &:hover {
            transform: scale(1.03);
            transition: 0.3s ease;
          }
        }
      }
    }
  }

  // 分页右对齐
  .pagination-box {
    margin-top: auto;
    padding-top: 30px;
    display: flex;
    justify-content: flex-end;
  }

  .article-writer {
    transition: color 0.18s;

    &:hover {
      color: var(--at-celadon);
      cursor: pointer;
    }
  }

  :deep(.el-button+.el-button) {
    margin-left: 0;
  }

  // 右侧排行榜
  .right-sidebar {
    display: flex;
    gap: 20px;
    flex-direction: column;
  }
}

.category-info {
  font-weight: bold;
  color: var(--at-text-main);
  padding-bottom: 10px;
  margin-bottom: 6px;
  border-bottom: 1px solid var(--at-divider-warm);
}

// ========== 移动端适配 (宽度 ≤ 768px) ==========
@media (max-width: 768px) {
  .front-layout {
    .main-wrapper {
      margin-top: 130px;                // 减小顶部间距（原为100px）
      flex-direction: column;
      gap: 16px;

      .article-container {
        width: 100%;
        padding: 0;

        .content-card-wrapper {
          padding: 16px;
          min-height: auto;

          .article-card {
            flex-direction: column;
            padding: 16px 0;

            .article-cover {
              width: 100%;
              height: auto;
              margin-right: 0;
              margin-bottom: 12px;

              .el-image {
                object-fit: cover;
              }
            }

            .article-info {
              .title {
                font-size: 18px;
                margin-bottom: 8px;
              }

              .summary {
                font-size: 13px;
                line-height: 1.4;
                min-height: auto;
                margin-bottom: 12px;
                display: -webkit-box;
                -webkit-line-clamp: 2;      // 最多显示两行摘要
                -webkit-box-orient: vertical;
                overflow: hidden;
              }

              .meta {
                flex-wrap: wrap;
                gap: 12px;
                font-size: 12px;
              }
            }
          }
        }

        .pagination-box {
          justify-content: center;
          padding-top: 20px;

          :deep(.el-pagination) {
            .btn-prev, .btn-next, .el-pager li {
              min-width: 32px;
              height: 32px;
              line-height: 32px;
            }
          }
        }
      }

      .right-sidebar {
        width: 100%;
        gap: 16px;
      }
    }
  }
}
</style>