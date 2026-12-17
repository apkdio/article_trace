<script setup>
import {ref, onMounted, onUnmounted, computed, nextTick, watch, h} from 'vue'
import {
  Search, SwitchButton, CaretBottom, User, Timer, Calendar,
  ChatLineRound, Delete, Bell, Sunny, Moon, ArrowDown, ArrowRight,
  Star, StarFilled
} from '@element-plus/icons-vue'
import {userInfoStore} from "@/stores/userInfo.js";
import {themeStore} from "@/stores/theme.js";
import avatar from "@/assets/defaultLogo.jpg";
import {
  addCommentService,
  addViewService, deleteCommentService,
  getArticleDetail,
  getCommentsService,
  getWriterInfoService
} from "@/api/article.js";
import {publicDataStore} from "@/stores/publicData.js";
import router from "@/router/index.js";
import {formatDate} from "@/utils/date.js";
import TopArticlesList from "@/components/TopArticlesList.vue";
import NotificationBell from "@/components/NotificationBell.vue";
import AuthorCard from "@/components/AuthorCard.vue";
import ReportButton from "@/components/ReportButton.vue";
import {goPersonalCenter, logout as doLogout} from "@/utils/auth.js";
import {searchConditions} from "@/stores/searchConditions.js";
import {getSiteFeatures} from "@/api/site.js";
import {renderMathIn} from "@/utils/mathRender.js";
import {errorText} from "@/utils/errorText.js";
import {notifyApiError} from "@/utils/requestError.js";
import {useRequestSeq} from "@/utils/useRequestSeq.js";
import {
  favoriteArticleService,
  likeArticleService,
  unfavoriteArticleService,
  unlikeArticleService
} from "@/api/interaction.js";
import {useActionGuard} from "@/utils/actionGuard.js";
import {ROLE, ROLE_LABELS, ROLE_TAG_TYPES} from "@/constants/role.js";
import {COMMENT_MAX_LENGTH} from "@/constants/limits.js";

const props = defineProps(["id"])
const loading = ref(true)
const topArticleLoading = ref(true)
const commentTotal = ref(0)
const comments = ref([])
const commentsLoading = ref(false)
const commentConditions = ref({
  articleId: props.id,
  pageNum: 1,
  pageSize: 10
})

const articleInfo = ref({})
const contentRef = ref()
const writerInfo = ref({})
const writerLoading = ref(true)
// 登录态跟随统一 store，401/登出清理后自动收起用户区
const isLogin = computed(() => Boolean(userInfoStore().id))
const publicData = publicDataStore()
const topArticles = computed(() => publicData.hotArticles)
// 切文章/重新加载文章时递增，用来作废旧文章的在途请求（互动/正文/作者/评论）
let articleEpoch = 0
// 同一篇文章内评论分页/增删也会重发，用序号保证只落下最后一次评论响应
const {next: nextCommentSeq, isLatest: isLatestComment} = useRequestSeq()
const {busyKey, run, reset} = useActionGuard()

// ---- 阅读辅助：目录 / 进度条 / 代码块复制 ----
const tocItems = ref([])
const activeTocId = ref('')
// 窄屏默认折叠：正文本来就窄，目录展开会顶走内容
const tocCollapsed = ref(window.innerWidth < 900)
const readingProgress = ref(0)
let tocObserver = null

const buildToc = () => {
  const root = contentRef.value
  if (!root) return
  const headings = Array.from(root.querySelectorAll('h1, h2, h3'))
  tocItems.value = headings
      .map((el, index) => {
        if (!el.id) el.id = `at-sec-${index}`
        return {id: el.id, text: el.textContent.trim(), level: Number(el.tagName.charAt(1))}
      })
      .filter(item => item.text)
  tocObserver?.disconnect()
  if (!tocItems.value.length) {
    activeTocId.value = ''
    return
  }
  activeTocId.value = tocItems.value[0].id
  tocObserver = new IntersectionObserver((entries) => {
    const visible = entries
        .filter(entry => entry.isIntersecting)
        .sort((a, b) => a.boundingClientRect.top - b.boundingClientRect.top)
    if (visible.length) activeTocId.value = visible[0].target.id
  }, {rootMargin: '-96px 0px -60% 0px'})
  headings.forEach(el => tocObserver.observe(el))
}

const scrollToHeading = (id) => {
  const el = document.getElementById(id)
  if (!el) return
  // 顶栏固定 80px，再留 20px，标题不会被压在栏下
  window.scrollTo({top: el.getBoundingClientRect().top + window.scrollY - 100, behavior: 'smooth'})
  activeTocId.value = id
}

const updateReadingProgress = () => {
  const root = contentRef.value
  if (!root) {
    readingProgress.value = 0
    return
  }
  const start = root.getBoundingClientRect().top + window.scrollY - 80
  const total = root.offsetHeight - window.innerHeight + 120
  const ratio = total > 0 ? (window.scrollY - start) / total : 0
  readingProgress.value = Math.min(1, Math.max(0, ratio))
}

const copyToClipboard = async (text) => {
  if (navigator.clipboard && window.isSecureContext) {
    await navigator.clipboard.writeText(text)
    return
  }
  // 非 HTTPS（局域网调试）时 clipboard API 不可用，退回旧接口
  const area = document.createElement('textarea')
  area.value = text
  area.style.position = 'fixed'
  area.style.opacity = '0'
  document.body.appendChild(area)
  area.select()
  document.execCommand('copy')
  document.body.removeChild(area)
}

const decorateCodeBlocks = () => {
  const root = contentRef.value
  if (!root) return
  root.querySelectorAll('pre').forEach((pre) => {
    if (pre.querySelector('.code-copy-btn')) return
    const btn = document.createElement('button')
    btn.type = 'button'
    btn.className = 'code-copy-btn'
    btn.textContent = '复制'
    btn.addEventListener('click', async () => {
      try {
        // 复制前先剔掉按钮本身，别把「复制」两个字写进剪贴板
        const clone = pre.cloneNode(true)
        clone.querySelector('.code-copy-btn')?.remove()
        await copyToClipboard(clone.textContent)
        btn.textContent = '已复制'
      } catch (e) {
        btn.textContent = '复制失败'
      }
      setTimeout(() => {
        btn.textContent = '复制'
      }, 1500)
    })
    pre.appendChild(btn)
  })
}

const setupReadingAids = () => {
  buildToc()
  decorateCodeBlocks()
  updateReadingProgress()
}

const canComment = computed(() => {
  return isLogin.value && userInfoStore().nickname && userInfoStore().nickname.trim() !== ""
})

// 评论开关：线上做个人备案时会关掉「新增」，历史评论仍照常展示（列表和总数不动）
const commentEnabled = ref(true)
// 站名与 logo 开关：同上，线上换备案名、页头不露 logo
const siteName = ref('文迹')
const logoEnabled = ref(true)
onMounted(async () => {
  try {
    const features = await getSiteFeatures()
    commentEnabled.value = features.commentEnabled
    siteName.value = features.displayName
    logoEnabled.value = features.logoEnabled
  } catch (e) {
    // 站点配置只影响页头与评论开关，失败时沿用默认值，不拖住正文
  }
})

const searchCondition = ref({
  categoryId: null,
  search: null,
  searchType: 0,
  nickName: null
})
const commentModel = ref({
  articleId: props.id,
  content: "",
  userId: null
})
onMounted(() => {
  addViewService(props.id)
  // 正文、作者、热榜、评论各自加载、各自撤遮罩，谁也不等谁
  getData()
  getTopArticles()
  getComments()
  window.addEventListener('scroll', updateReadingProgress, {passive: true})
  window.addEventListener('resize', updateReadingProgress)
})

onUnmounted(() => {
  articleEpoch += 1
  window.removeEventListener('scroll', updateReadingProgress)
  window.removeEventListener('resize', updateReadingProgress)
  tocObserver?.disconnect()
})

// 同一条路由换文章（从热榜点进来）时组件会被复用，这里重跑一遍加载与阅读辅助
watch(() => props.id, (id) => {
  articleEpoch += 1
  reset()
  loading.value = true
  writerLoading.value = true
  articleInfo.value = {}
  writerInfo.value = {}
  tocItems.value = []
  activeTocId.value = ''
  readingProgress.value = 0
  comments.value = []
  commentTotal.value = 0
  commentConditions.value = {articleId: id, pageNum: 1, pageSize: 10}
  commentModel.value.articleId = id
  commentModel.value.content = ''
  window.scrollTo({top: 0})
  addViewService(id)
  getData()
  getComments()
})

const getData = async () => {
  const articleId = props.id
  const epoch = articleEpoch
  let writerRequested = false
  try {
    const data = await getArticleDetail(articleId)
    if (epoch !== articleEpoch || props.id !== articleId) return
    if (data.code === 0) {
      articleInfo.value = data.data
      document.title = data.data.title ? data.data.title : "无标题"
      // 正文到手先撤主区遮罩，公式/目录延后一帧装饰，不阻塞首屏
      loading.value = false
      const writerName = data.data.createUserName
      if (writerName) {
        writerRequested = true
        loadWriter(writerName, epoch)
      }
      await nextTick()
      if (epoch !== articleEpoch || props.id !== articleId) return
      requestAnimationFrame(() => {
        if (epoch !== articleEpoch || props.id !== articleId) return
        renderMathIn(contentRef.value)
        setupReadingAids()
      })
    } else {
      ElMessage.error(errorText(data.message, '获取文章失败！'))
    }
  } catch (e) {
    if (epoch !== articleEpoch || props.id !== articleId) return
    notifyApiError(e, "服务器响应失败！")
  } finally {
    if (epoch === articleEpoch && props.id === articleId) {
      loading.value = false
      if (!writerRequested) writerLoading.value = false
    }
  }
}

const loadWriter = async (username, epoch = articleEpoch) => {
  if (epoch !== articleEpoch) return
  if (!username) {
    writerLoading.value = false
    return
  }
  try {
    const writerData = await getWriterInfoService(username)
    if (epoch !== articleEpoch) return
    if (writerData.code === 0) {
      writerInfo.value = writerData.data
    }
  } catch (e) {
    // 作者信息失败不影响正文阅读
  } finally {
    if (epoch === articleEpoch) writerLoading.value = false
  }
}

const getComments = async () => {
  const epoch = articleEpoch
  const seq = nextCommentSeq()
  const conditions = {...commentConditions.value}
  commentsLoading.value = true
  try {
    const data = await getCommentsService(conditions)
    if (epoch !== articleEpoch || !isLatestComment(seq)) return
    if (data.code === 0) {
      comments.value = data.data.items
      commentTotal.value = data.data.total
    } else {
      comments.value = []
      commentTotal.value = 0
    }
  } catch (e) {
    if (epoch !== articleEpoch || !isLatestComment(seq)) return
    notifyApiError(e, "服务器响应失败！")
  } finally {
    if (epoch === articleEpoch && isLatestComment(seq)) commentsLoading.value = false
  }
}

const AddComment = async () => {
  if (!commentModel.value.content.trim()) return ElMessage.warning("评论内容不能为空")
  const articleId = props.id
  const epoch = articleEpoch
  try {
    const res = await addCommentService({
      ...commentModel.value,
      articleId,
      userId: userInfoStore().id
    })
    if (epoch !== articleEpoch || props.id !== articleId) return
    if (res.code === 0) {
      ElMessage.success("发表成功")
      commentModel.value.content = ""
      commentConditions.value.pageNum = 1
      await getComments()
    } else {
      ElMessage.error(`发表失败！${errorText(res.message, '请稍后重试')}`)
    }
  } catch (e) {
    if (epoch !== articleEpoch || props.id !== articleId) return
    notifyApiError(e, "服务器响应失败！")
  }
}

const DeleteComment = (commentId) => {
  const articleId = props.id
  const epoch = articleEpoch
  run(`comment:${commentId}`, async () => {
    try {
      await ElMessageBox.confirm('确定要删除这条评论吗？', '提示', {
        confirmButtonText: '确定',
        cancelButtonText: '取消',
        type: 'warning'
      })
    } catch {
      ElMessage.info("取消删除！")
      return
    }
    if (epoch !== articleEpoch || props.id !== articleId) return
    try {
      const res = await deleteCommentService(commentId, articleId)
      if (epoch !== articleEpoch || props.id !== articleId) return
      if (res.code === 0) {
        ElMessage.success("已删除")
        await getComments()
      } else {
        ElMessage.error(errorText(res.message, "删除失败!"))
      }
    } catch (e) {
      if (epoch !== articleEpoch || props.id !== articleId) return
      notifyApiError(e, "删除失败，请稍后重试")
    }
  })
}

const onCurrentChange = (num) => {
  commentConditions.value.pageNum = num
  getComments()
}

const getTopArticles = async () => {
  try {
    await publicData.loadHotArticles()
  } catch (e) {
    console.error(e)
  } finally {
    topArticleLoading.value = false
  }
}

const switchCommand = (command) => {
  if (command === "profile") goPersonalCenter()
  else if (command === "logout") {
    doLogout()
  }
}

// ---- 点赞 / 收藏：先改界面再发请求，失败回滚；请求在飞时按钮置灰 + loading ----
const openLoginGuide = (action) => {
  const target = {name: 'Login', query: {redirect: router.currentRoute.value.fullPath}}
  ElMessage({
    type: 'warning',
    // 可操作的引导不自动消失，给键盘/读屏用户留出 Tab 到链接的时间
    duration: 0,
    showClose: true,
    message: h('span', null, [
      `请先登录后再${action} `,
      h('a', {
        href: router.resolve(target).href,
        style: 'color: var(--el-color-primary); cursor: pointer; text-decoration: underline;',
        onClick: (e) => {
          // 保留 Ctrl/Shift/Alt 点击与中键的新标签打开行为，普通左键留在 SPA 内跳转
          if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return
          e.preventDefault()
          router.push(target)
        }
      }, '去登录')
    ])
  })
}

const applyOptimistic = (flagKey, countKey, next) => {
  const prev = {flag: articleInfo.value[flagKey], count: articleInfo.value[countKey] || 0}
  articleInfo.value[flagKey] = next
  articleInfo.value[countKey] = Math.max(0, prev.count + (next ? 1 : -1))
  return prev
}

const rollbackInteraction = (flagKey, countKey, prev) => {
  articleInfo.value[flagKey] = prev.flag
  articleInfo.value[countKey] = prev.count
}

const toggleInteraction = async (articleId, epoch, flagKey, countKey, actionText, requestFn) => {
  const next = !articleInfo.value[flagKey]
  const prev = applyOptimistic(flagKey, countKey, next)
  try {
    const res = await requestFn(next)
    // 同路由已切到别的文章（或又切回来触发了新一轮加载）：旧响应不能再改当前文章
    if (props.id !== articleId || epoch !== articleEpoch) return
    if (res.code === 0) {
      articleInfo.value[flagKey] = res.data[flagKey]
      articleInfo.value[countKey] = res.data[countKey]
    } else {
      rollbackInteraction(flagKey, countKey, prev)
      ElMessage.error(errorText(res.message, '操作失败！'))
    }
  } catch (e) {
    if (props.id !== articleId || epoch !== articleEpoch) return
    rollbackInteraction(flagKey, countKey, prev)
    notifyApiError(e, `${actionText}失败，请稍后重试`)
  }
}

const toggleLike = () => {
  if (!isLogin.value) return openLoginGuide('点赞')
  const articleId = props.id
  const epoch = articleEpoch
  run('like', () => toggleInteraction(articleId, epoch, 'liked', 'likeCount', '点赞',
      (next) => (next ? likeArticleService(articleId) : unlikeArticleService(articleId))))
}

const toggleFavorite = () => {
  if (!isLogin.value) return openLoginGuide('收藏')
  const articleId = props.id
  const epoch = articleEpoch
  run('favorite', () => toggleInteraction(articleId, epoch, 'favorited', 'favoriteCount', '收藏',
      (next) => (next ? favoriteArticleService(articleId) : unfavoriteArticleService(articleId))))
}



const pushSearch = (type) => {
  searchConditions().state = 1
  if (type === 0) {
    searchConditions().searchCondition.search = searchCondition.value.search
    searchConditions().searchCondition.searchType = searchCondition.value.searchType
  } else if (type === 1) {
    searchConditions().searchCondition.nickName = articleInfo.value.createUserName || "unknown"
  } else if (type === 2) {
    searchConditions().searchCondition.categoryId = articleInfo.value.categoryId || -1
  }
  router.push({name: "PublicHome"})
}
</script>

<template>
  <div class="front-layout">
    <!-- 阅读进度：按正文区间算，本文读完到 100% -->
    <div v-if="!loading && readingProgress > 0" class="reading-progress"
         :style="{width: (readingProgress * 100) + '%'}"></div>
    <el-header class="custom-header">
      <div class="logo-area" v-if="logoEnabled" @click="router.push({name: 'PublicHome'})">
        <div class="logo-img"></div>
      </div>
      <div class="spacer-div"></div>
      <div class="search-section">
        <div class="search-input-composite">
          <div class="search-type-segmented">
            <span :class="{ active: String(searchCondition.searchType) !== '1' }"
                  @click="searchCondition.searchType = 0">标题</span>
            <span :class="{ active: String(searchCondition.searchType) === '1' }"
                  @click="searchCondition.searchType = 1">作者</span>
          </div>
          <el-input v-model="searchCondition.search" placeholder="搜索感兴趣的内容..." :prefix-icon="Search"
                    class="custom-search" @keyup.enter="pushSearch(0)"/>
        </div>
        <el-button :icon="Search" circle @click="pushSearch(0)"/>
        <el-tooltip
            class="box-item"
            effect="light"
            :content="themeStore().isDark ? '切换亮色模式' : '切换暗黑模式'"
            placement="bottom"
        >
          <el-button :icon="themeStore().isDark ? Sunny : Moon" circle @click="themeStore().toggleTheme"/>
        </el-tooltip>
        <!-- 站内通知：与门户页一致，放在按钮组里、复用圆形按钮样式（未登录不显示）-->
        <el-tooltip
            v-if="isLogin && userInfoStore().sessionReady"
            class="box-item"
            effect="light"
            content="通知"
            placement="bottom"
        >
          <NotificationBell v-slot="{ open }">
            <el-button :icon="Bell" circle @click="open"/>
          </NotificationBell>
        </el-tooltip>
      </div>
      <div class="spacer-div"></div>
      <div class="user-area-wrapper">
        <div class="user-action">
          <el-button v-if="!isLogin" type="primary" plain round @click="router.push({name: 'Login'})">登录</el-button>
          <el-dropdown v-else placement="bottom-end" @command="switchCommand">
            <span class="el-dropdown__box">
              <span class="welcome-text">欢迎回来！
                <span class="username">{{ userInfoStore().nickname || "匿名用户" }}</span>
                <el-tag size="small" v-if="ROLE_LABELS[userInfoStore().type]" round
                        :type="ROLE_TAG_TYPES[userInfoStore().type]"
                        style="margin-bottom: 2px" disable-transitions>{{ ROLE_LABELS[userInfoStore().type] }}</el-tag>
              </span>
              <el-avatar :size="36" :src="userInfoStore().userPicThumbSrc || avatar"/>
              <el-icon class="arrow"><CaretBottom/></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile" :icon="User">个人中心</el-dropdown-item>
                <el-dropdown-item command="logout" :icon="SwitchButton">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </div>
    </el-header>

    <el-container class="outer-container">
      <el-container class="main-wrapper">
        <el-main class="article-container" v-loading="loading">
          <div class="content-card-wrapper" v-if="articleInfo">
            <div class="article-detail-header">
              <div class="article-top-nav">
                <button type="button" class="back-list-link" @click="router.push({name: 'PublicHome'})">
                  ← 返回文章列表
                </button>
              </div>
              <h1 class="main-title">{{ articleInfo.title }}</h1>
              <div class="main-meta">
                <div class="meta-left">
                  <span v-if="articleInfo.categoryName" class="category-chip" @click="pushSearch(2)">
                    {{ articleInfo.categoryName }}
                  </span>
                  <span v-else class="category-chip is-uncategorized" @click="pushSearch(2)">未分类</span>
                  <span class="item-nickname" @click="pushSearch(1)"><el-icon><User/></el-icon> {{
                      articleInfo.createUserName
                    }}</span>
                  <!-- 与首页统一：读者看到的是发布时间，不是最后改动时间 -->
                  <span class="item"><el-icon><Calendar/></el-icon> {{
                      formatDate(articleInfo.createTime)
                    }}</span>
                  <span class="item"><el-icon><Timer/></el-icon> 阅读 {{ articleInfo.views }}</span>
                </div>
                <div class="header-actions">
                  <div class="interact-actions">
                    <el-button class="interact-btn like-btn" :class="{active: articleInfo.liked}" round
                               :loading="busyKey === 'like'" :disabled="busyKey != null"
                               @click="toggleLike">
                      <template #icon>
                        <el-icon class="interact-icon">
                          <svg viewBox="0 0 24 24" :fill="articleInfo.liked ? 'currentColor' : 'none'" stroke="currentColor"
                               :stroke-width="articleInfo.liked ? 1.2 : 1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                            <path d="M7 10v12H4a1 1 0 0 1-1-1v-10a1 1 0 0 1 1-1h3z"/>
                            <path d="M7 10l4.2-6.6a1.6 1.6 0 0 1 2.9.9V9h4.6a2 2 0 0 1 2 2.4l-1.3 7.6A2 2 0 0 1 17.4 21H7"/>
                          </svg>
                        </el-icon>
                      </template>
                      {{ articleInfo.liked ? '已赞' : '点赞' }} {{ articleInfo.likeCount ?? 0 }}
                    </el-button>
                    <el-button class="interact-btn fav-btn" :class="{active: articleInfo.favorited}" round
                               :loading="busyKey === 'favorite'" :disabled="busyKey != null"
                               @click="toggleFavorite">
                      <template #icon>
                        <el-icon class="interact-icon">
                          <StarFilled v-if="articleInfo.favorited"/>
                          <Star v-else/>
                        </el-icon>
                      </template>
                      {{ articleInfo.favorited ? '已收藏' : '收藏' }} {{ articleInfo.favoriteCount ?? 0 }}
                    </el-button>
                  </div>
                  <div class="header-report">
                    <ReportButton target-type="article" :target-id="props.id" :owner-id="articleInfo.createUser"
                                  label="举报文章"/>
                  </div>
                </div>
              </div>
            </div>

            <div class="article-detail-cover" v-if="articleInfo.coverImgSrc">
              <el-image :src="articleInfo.coverImgSrc" fit="contain" :preview-src-list="[articleInfo.coverImgSrc]"/>
            </div>

            <div ref="contentRef" class="article-detail-content article-body" v-html="articleInfo.content"></div>

            <!-- 长文读到底部时不必再滚回顶部，顺手可点 -->
            <div class="article-end-interact">
              <span class="end-interact-tip">如果觉得这篇文章有收获，不妨留个印记</span>
              <div class="end-interact-btns">
                <el-button class="interact-btn like-btn is-large" :class="{active: articleInfo.liked}" round
                           :loading="busyKey === 'like'" :disabled="busyKey != null"
                           @click="toggleLike">
                  <template #icon>
                    <el-icon class="interact-icon">
                      <svg viewBox="0 0 24 24" :fill="articleInfo.liked ? 'currentColor' : 'none'" stroke="currentColor"
                           :stroke-width="articleInfo.liked ? 1.2 : 1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                        <path d="M7 10v12H4a1 1 0 0 1-1-1v-10a1 1 0 0 1 1-1h3z"/>
                        <path d="M7 10l4.2-6.6a1.6 1.6 0 0 1 2.9.9V9h4.6a2 2 0 0 1 2 2.4l-1.3 7.6A2 2 0 0 1 17.4 21H7"/>
                      </svg>
                    </el-icon>
                  </template>
                  {{ articleInfo.liked ? '已赞' : '点赞' }} {{ articleInfo.likeCount ?? 0 }}
                </el-button>
                <el-button class="interact-btn fav-btn is-large" :class="{active: articleInfo.favorited}" round
                           :loading="busyKey === 'favorite'" :disabled="busyKey != null"
                           @click="toggleFavorite">
                  <template #icon>
                    <el-icon class="interact-icon">
                      <StarFilled v-if="articleInfo.favorited"/>
                      <Star v-else/>
                    </el-icon>
                  </template>
                  {{ articleInfo.favorited ? '已收藏' : '收藏' }} {{ articleInfo.favoriteCount ?? 0 }}
                </el-button>
              </div>
            </div>

            <div class="comment-section">
              <div class="comment-divider">
                <span><el-icon><ChatLineRound/></el-icon> 评论交流 ({{ commentTotal }})</span>
              </div>

              <div class="comment-input-area" v-if="commentEnabled">
                <div v-if="!canComment" class="comment-mask">
                  <router-link v-if="!isLogin" target="_blank" :to="{name:'Login'}" class="mask-link login-type">
                    去登录
                  </router-link>
                  <router-link v-else target="_blank" :to="{name:'ReaderInfo'}" class="mask-link info-type">去完善资料
                  </router-link>
                  <span class="mask-text">后发表评论</span>
                </div>

                <el-input v-model="commentModel.content" type="textarea" :rows="3" :disabled="!canComment"
                          placeholder="友善发言，记录思想..." :maxlength="COMMENT_MAX_LENGTH" show-word-limit/>
                <div class="comment-btn-row" v-if="canComment">
                  <el-button type="primary" :disabled="!canComment" @click="AddComment">发表评论</el-button>
                </div>
              </div>
              <el-alert v-else class="comment-closed" type="info" :closable="false" show-icon
                        title="评论功能暂未开放"/>

              <div class="comment-pagination" v-if="commentTotal > 0">
                <el-pagination small background layout="prev, pager, next" :total="commentTotal"
                               :current-page="commentConditions.pageNum"
                               :page-size="commentConditions.pageSize" @current-change="onCurrentChange"/>
              </div>

              <div class="comment-list" v-loading="commentsLoading">
                <template v-if="comments.length > 0">
                  <div v-for="item in comments" :key="item.id" class="comment-item">
                    <el-avatar :size="40" :src="item.userPicThumbSrc || avatar"/>
                    <div class="comment-main">
                      <div class="comment-user-info">
                        <span class="comment-nickname">{{ item.nickName }}</span>
                        <span class="comment-time">{{ item.createTime }}</span>
                        <span class="comment-email">< {{ item.email }} ></span>
                      </div>
                      <div class="comment-content">{{ item.content }}</div>
                    </div>
                    <div class="comment-action">
                      <ReportButton target-type="comment" :target-id="item.id" :owner-id="item.userId"/>
                      <el-button
                          v-if="isLogin && (userInfoStore().id === item.userId || userInfoStore().type === ROLE.MASTER || userInfoStore().id === articleInfo.createUser)"
                          :icon="Delete" type="danger" link
                          :disabled="busyKey != null" :loading="busyKey === `comment:${item.id}`"
                          @click="DeleteComment(item.id)">删除
                      </el-button>
                    </div>
                  </div>
                </template>
                <el-empty v-else-if="!commentsLoading" description="暂无评论，快来抢沙发吧~" :image-size="80"/>
              </div>
            </div>
          </div>
        </el-main>

        <el-aside width="320px" class="right-sidebar">
          <!-- 目录：不足两节就不显示；默认展开，窄屏默认折叠（见 tocCollapsed 初值） -->
          <div v-if="tocItems.length > 1" class="toc-card">
            <div class="toc-head" @click="tocCollapsed = !tocCollapsed">
              <span class="toc-title">目录</span>
              <span class="toc-count">{{ tocItems.length }} 节</span>
              <el-icon class="toc-toggle">
                <ArrowDown v-if="!tocCollapsed"/>
                <ArrowRight v-else/>
              </el-icon>
            </div>
            <ul v-show="!tocCollapsed" class="toc-list">
              <li v-for="item in tocItems" :key="item.id"
                  :class="['toc-item', 'level-' + item.level, {active: item.id === activeTocId}]"
                  :title="item.text"
                  @click="scrollToHeading(item.id)">
                {{ item.text }}
              </li>
            </ul>
          </div>
          <AuthorCard :info="writerInfo" :loading="writerLoading" default-name="文迹作者" contact-prefix="联系作者："
                      header-bg="linear-gradient(135deg, #35736e 0%, #2c4c5e 100%)">
            <template #role>
              <el-tag size="small" v-if="writerInfo.type === ROLE.MASTER" type="danger" disable-transitions>{{ ROLE_LABELS[ROLE.MASTER] }}</el-tag>
              <el-tag size="small" v-else type="warning" disable-transitions>{{ ROLE_LABELS[ROLE.AUTHOR] }}</el-tag>
            </template>
            <template #actions>
              <ReportButton target-type="user" :target-id="writerInfo.id" :owner-id="writerInfo.id"
                            label="举报该作者"/>
            </template>
          </AuthorCard>

          <TopArticlesList :articles="topArticles" :loading="topArticleLoading"/>
        </el-aside>
      </el-container>

      <el-footer class="custom-footer">© {{ new Date().getFullYear() }} {{ siteName }} · MIT License</el-footer>
    </el-container>
  </div>
</template>

<style lang="scss" scoped>
.front-layout {
  min-height: 100vh;
  background-color: var(--at-bg-page);
  scrollbar-gutter: stable;

  // 顶部阅读进度：压在固定头栏的最上沿，不占布局
  .reading-progress {
    position: fixed;
    top: 0;
    left: 0;
    height: 3px;
    background: linear-gradient(90deg, var(--at-celadon, #35736e), var(--at-celadon-dark, #1f5c5a));
    z-index: 200;
    transition: width 0.12s linear;
  }

  .outer-container {
    margin: 0 auto;
    padding: 0 20px;
    max-width: 1450px;
  }

  // Header 样式补全
  .custom-header {
    background: var(--at-bg-header);
    height: 80px !important;
    display: flex;
    align-items: center;
    border-bottom: 1px solid var(--at-border-warm);
    box-shadow: 0 2px 12px rgba(44, 42, 38, 0.04);
    z-index: 100;
    position: fixed;
    width: 100%;

    .logo-area {
      display: flex;
      align-items: center;
      height: 100%;
      cursor: pointer;

      .logo-img {
        width: 120px;
        height: 100%;
        background: url('@/assets/logo.png') no-repeat center / 120px auto;
        margin-bottom: 5px;
      }
    }

    .spacer-div {
      flex: 1;
    }

    .search-input-composite {
      display: flex;
      align-items: center;
      background: var(--at-bg-tint);
      border: 1px solid var(--at-border-warm);
      border-radius: 20px;
      padding: 3px 10px 3px 4px;
      height: 36px;
      width: 350px;
      transition: all 0.2s;

      &:focus-within {
        background: var(--at-bg-card);
        border-color: var(--at-celadon);
        box-shadow: 0 0 0 2px rgba(43, 122, 120, 0.12);
      }
    }

    .search-type-segmented {
      display: inline-flex;
      background: rgba(44, 42, 38, 0.055);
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
          box-shadow: 0 1px 2px rgba(44, 42, 38, 0.08);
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

    .search-section {
      display: flex;
      align-items: center;
      gap: 10px;
      flex-shrink: 0;
    }

    .user-area-wrapper {
      display: flex;
      align-items: center;
      justify-content: flex-end;
      min-width: 260px;
      flex-shrink: 0;

      .welcome-text {
        font-size: 15px;
        text-align: right;
        color: var(--at-text-regular);
        white-space: nowrap;

        .username {
          color: var(--at-text-main);
          font-weight: 600;
          padding: 0 5px 0 2px;
          text-align: center;
        }
      }
    }
  }

  .main-wrapper {
    margin-top: 100px;
    gap: 20px;
    /* 两栏同高：右侧热门榜比文章卡片长时，卡片跟着撑到底，不留半截 */
    align-items: stretch;
  }

  // 左侧内容区
  .article-container {
    padding: 0;
    display: flex;
    flex-direction: column;

    .content-card-wrapper {
      /* 只能涨不能缩：flex-shrink 会让长文章被压成侧栏高度，正文与评论溢出卡片背景 */
      flex: 1 0 auto;
      background: var(--at-bg-card);
      border-radius: 12px;
      padding: 28px 40px;
      min-height: 686px;
      border: 1px solid var(--at-border-warm);
      box-shadow: 0 2px 12px rgba(44, 42, 38, 0.03);

      .article-top-nav {
        display: flex;
        align-items: center;
        margin-bottom: 10px;
      }

      .back-list-link {
        display: inline-flex;
        align-items: center;
        gap: 5px;
        padding: 4px 10px;
        margin-left: -10px;
        border-radius: 6px;
        border: none;
        background: transparent;
        color: var(--at-text-secondary);
        font-size: 13.5px;
        cursor: pointer;
        transition: background-color 0.18s, color 0.18s;

        &:hover {
          background: var(--at-bg-stat);
          color: var(--at-celadon);
        }
      }

      .main-title {
        font-size: 30px;
        font-weight: 700;
        margin: 0 0 16px;
        color: var(--at-text-main);
        line-height: 1.38;
      }

      .header-actions {
        display: flex;
        align-items: center;
        flex-wrap: wrap;
        gap: 10px 14px;
        flex-shrink: 0;

        .interact-actions {
          display: flex;
          align-items: center;
          gap: 8px;
        }
      }

      /* 顶部 meta 栏与文末收尾栏共用同一套赞 / 藏胶囊按钮样式 */
      .interact-btn {
        height: 28px;
        padding: 0 12px;
        font-size: 12.5px;
        color: var(--at-text-regular);
        background: var(--at-bg-card);
        border-color: var(--at-border-warm);
        transition: color 0.18s, border-color 0.18s, background-color 0.18s;

        & + .interact-btn {
          margin-left: 0;
        }

        &.is-large {
          height: 36px;
          padding: 0 20px;
          font-size: 13.5px;
        }

        &:hover:not(.is-disabled) {
          color: var(--at-celadon);
          border-color: var(--at-celadon);
          background: var(--at-bg-card);
        }

        &.active:not(.is-loading) .interact-icon {
          animation: interact-pop 0.28s cubic-bezier(0.22, 1, 0.36, 1);
        }

        &.active.like-btn:not(.is-disabled) {
          color: var(--at-celadon);
          border-color: var(--at-celadon);
          background: var(--at-celadon-tag-bg);
        }

        &.active.fav-btn:not(.is-disabled) {
          color: var(--at-fav-active-color);
          border-color: var(--at-fav-active-color);
          background: var(--at-fav-active-bg);
        }
      }

      .article-end-interact {
        margin-top: 44px;
        padding-top: 26px;
        border-top: 1px dashed var(--at-divider-warm);
        display: flex;
        flex-direction: column;
        align-items: center;
        gap: 14px;

        .end-interact-tip {
          font-size: 13px;
          color: var(--at-text-secondary);
          letter-spacing: 0.3px;
        }

        .end-interact-btns {
          display: flex;
          align-items: center;
          justify-content: center;
          flex-wrap: wrap;
          gap: 12px;
        }
      }

      .header-report {
        display: flex;
        align-items: center;
        flex-shrink: 0;
      }

      .main-meta {
        display: flex;
        align-items: center;
        justify-content: space-between;
        background: var(--at-bg-stat);
        border-radius: 8px;
        padding: 11px 16px;
        margin-bottom: 30px;
        color: var(--at-text-secondary);
        font-size: 13px;

        .meta-left {
          display: flex;
          align-items: center;
          flex-wrap: wrap;
          gap: 18px;

          .item-nickname {
            display: inline-flex;
            align-items: center;
            gap: 4px;
            color: var(--at-text-regular);
            font-weight: 500;
            transition: color 0.18s;

            &:hover {
              color: var(--at-celadon);
              cursor: pointer;
            }
          }

          .item {
            display: inline-flex;
            align-items: center;
            gap: 4px;
          }
        }
      }

      .article-detail-cover {
        border-radius: 8px;
        overflow: hidden;
        margin-bottom: 30px;

        .el-image {
          width: 100%;
          height: 480px;
        }
      }

      .article-detail-content {
        font-size: 17px;
        line-height: 1.9;
        color: var(--at-text-main);
        /* 正文 div 带 article-body 类（拿排版样式），继承自编辑器时代的 height:100% 规则要压掉，
           否则卡片被 flex 定高后正文会变成卡片内部的滚动区，评论区被顶出卡片 */
        height: auto;
        overflow: visible;

        :deep(p) {
          // 行高 1.9 本身已带约 0.9em 的上下留白；再留 0.1em，段间视觉空白约半行
          margin-bottom: 0.1em;
        }

        // 内联图片（base64）自身不带尺寸约束：不限宽会把正文容器掉变形
        :deep(img) {
          max-width: 100%;
          height: auto;
          border-radius: 6px;
          display: block;
          margin: 20px auto;
        }

        // 代码块：右上角浮一个复制按钮（按钮由 decorateCodeBlocks 动态插入）
        :deep(pre) {
          position: relative;
        }

        :deep(.code-copy-btn) {
          position: absolute;
          top: 8px;
          right: 8px;
          padding: 2px 8px;
          font-size: 12px;
          line-height: 1.6;
          color: #c9d5e0;
          background: rgba(255, 255, 255, 0.08);
          border: 1px solid rgba(255, 255, 255, 0.18);
          border-radius: 6px;
          cursor: pointer;
          opacity: 0;
          transition: opacity 0.15s, background 0.15s;

          &:hover {
            background: rgba(255, 255, 255, 0.16);
          }
        }

        :deep(pre:hover .code-copy-btn) {
          opacity: 1;
        }

        // 触屏没有 hover，按钮常显但压暗
        @media (hover: none) {
          :deep(.code-copy-btn) {
            opacity: 0.75;
          }
        }
      }
    }
  }

  // 右侧侧边栏补全
  .right-sidebar {
    display: flex;
    flex-direction: column;
    gap: 20px;
    // Element Plus 给 el-aside 默认 overflow:auto，会把它变成滚动容器，目录的 sticky 就失效
    overflow: visible;

    // 目录卡片跟着滚，长文里随时能跳章节
    .toc-card {
      position: sticky;
      top: 96px;
      z-index: 5;
      background: var(--at-bg-card);
      border: 1px solid var(--at-border-warm);
      border-radius: 10px;
      padding: 10px 6px 8px;
      box-shadow: var(--at-shadow-card);

      .toc-head {
        display: flex;
        align-items: center;
        gap: 8px;
        padding: 2px 10px 8px;
        cursor: pointer;
        user-select: none;

        .toc-title {
          font-weight: 600;
          color: var(--at-text-main);
        }

        .toc-count {
          font-size: 12px;
          color: var(--at-text-secondary);
        }

        .toc-toggle {
          margin-left: auto;
          color: var(--at-text-secondary);
        }
      }

      .toc-list {
        list-style: none;
        margin: 0;
        padding: 6px 0 0;
        max-height: 46vh;
        overflow-y: auto;
        border-top: 1px dashed var(--at-border-warm);
      }

      .toc-item {
        font-size: 13px;
        line-height: 1.5;
        color: var(--at-text-regular);
        padding: 4px 10px;
        border-radius: 6px;
        cursor: pointer;
        overflow: hidden;
        text-overflow: ellipsis;
        white-space: nowrap;
        transition: background 0.15s, color 0.15s;

        &:hover {
          background: var(--at-row-hover);
          color: var(--at-celadon);
        }

        &.active {
          background: var(--at-row-hover);
          color: var(--at-celadon);
          font-weight: 600;
        }

        &.level-2 {
          padding-left: 24px;
        }

        &.level-3 {
          padding-left: 38px;
          font-size: 12.5px;
        }
      }
    }
  }

  // 评论区样式优化
  .comment-section {
    margin-top: 60px;

    .comment-list {
      position: relative;
      min-height: 80px;
    }

    .comment-divider {
      font-size: 18px;
      font-weight: 600;
      border-bottom: 2px solid var(--at-divider-warm);
      padding-bottom: 10px;
      margin-bottom: 20px;
    }

    .comment-input-area {
      position: relative;

      .comment-mask {
        position: absolute;
        top: 0;
        left: 0;
        width: 100%;
        height: 100%;
        z-index: 10;
        background: var(--at-mask-bg);
        backdrop-filter: blur(4px);
        display: flex;
        align-items: center;
        justify-content: center;
        border-radius: 4px;
        border: 1px solid var(--at-border-warm);

        .mask-link {
          font-size: 14px;
          font-weight: bold;
          text-decoration: none;

          &.login-type {
            color: var(--at-celadon);
          }

          &.info-type {
            color: #e6a23c;
          }
        }
      }

      .comment-btn-row {
        display: flex;
        justify-content: flex-end;
        margin-top: 10px;
      }
    }

    .comment-list .comment-item {
      display: flex;
      gap: 15px;
      padding: 20px 0;
      border-bottom: 1px solid var(--at-divider-warm);

      .comment-main {
        flex: 1;

        .comment-user-info {
          margin-bottom: 8px;

          .comment-nickname {
            font-weight: bold;
            margin-right: 10px;
            color: var(--at-text-main);
          }

          .comment-time {
            font-size: 12px;
            color: var(--at-text-secondary);
            margin-right: 20px;
          }

          .comment-email {
            font-size: 12px;
            color: var(--at-text-secondary);
          }
        }

        .comment-content {
          font-size: 15px;
          color: var(--at-text-main);
          line-height: 1.6;
        }
      }
    }
  }

  .custom-footer {
    text-align: center;
    color: var(--at-text-secondary);
    font-size: 13px;
    padding: 30px 0;
  }
}



// ========== 移动端适配 (宽度 ≤ 768px) ==========
@media (max-width: 768px) {
  .front-layout {
    .custom-header {
      height: auto !important;
      min-height: 70px;
      padding: 10px 12px;
      flex-wrap: wrap;
      margin-bottom: 0;

      .logo-area {
        flex-shrink: 0;
        min-width: 80px;
        margin-right: auto;

        .logo-img {
          width: 60px;
          height: 30px;
          background: url('@/assets/logo.png') no-repeat center / cover;
        }
      }

      .spacer-div {
        display: none;
      }

      .search-section {
        order: 3;
        width: 100%;
        margin-top: 12px;
        gap: 8px;

        .search-input-composite {
          flex: 1;
          width: auto;
        }

        .el-button {
          padding: 8px;
        }
      }

      .user-area-wrapper {
        min-width: auto;
        flex-shrink: 1;
        gap: 8px;

        .welcome-text {
          display: inline-flex;
          align-items: center;
          font-size: 13px;

          .username {
            max-width: 80px;
            overflow: hidden;
            text-overflow: ellipsis;
            vertical-align: bottom;
          }
        }
      }
    }

    .main-wrapper {
      margin-top: 130px; // 减小头部固定间距
      flex-direction: column; // 右侧边栏下移
      gap: 16px;

      .article-container {
        width: 100%;
        padding: 0;

        .content-card-wrapper {
          padding: 20px 16px; // 减小内边距
          min-height: auto;

          .main-title {
            font-size: 24px; // 标题缩小
            margin-bottom: 12px;
          }

          .main-meta {
            flex-direction: column; // 元信息纵向排列
            align-items: flex-start;
            gap: 10px;
            padding: 10px 12px;

            .meta-left {
              flex-wrap: wrap;
              gap: 12px;
              font-size: 12px;
            }
          }

          .article-detail-cover .el-image {
            height: auto;
            max-height: 240px; // 封面图高度限制
          }

          .article-detail-content {
            font-size: 16px; // 正文略缩小
            line-height: 1.7;
          }
        }
      }

      .right-sidebar {
        width: 100%;
        gap: 16px;

        // 窄屏侧边栏落在正文下方：目录不再吸顶，避免遮住内容
        .toc-card {
          position: static;
        }
      }
    }

    // 评论区适配
    .comment-section {
      margin-top: 40px;

      .comment-divider {
        font-size: 16px;
      }

      .comment-input-area {
        .comment-mask {
          height: 100%;   // 盖住整个输入区，按钮在未登录时不渲染
        }
      }

      .comment-list .comment-item {
        gap: 12px;

        .comment-main {
          .comment-user-info {
            flex-wrap: wrap;

            .comment-time,
            .comment-email {
              display: inline-block;
              margin-top: 4px;
            }
          }

          .comment-content {
            font-size: 14px;
          }
        }
      }
    }

    .custom-footer {
      padding: 20px 0;
    }
  }
}

@keyframes interact-pop {
  0% {
    transform: scale(1);
  }
  45% {
    transform: scale(1.24);
  }
  100% {
    transform: scale(1);
  }
}
</style>