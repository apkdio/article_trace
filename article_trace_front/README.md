# 文迹 · 前端（article_trace_front）

基于 **Vue 3 + Vite + Element Plus** 的文章平台前端，采用 Pinia 状态管理、Vue Router 路由，Axios 封装后端接口请求。

## 技术栈

| 类别 | 技术 | 版本 |
|---|---|---|
| 框架 | Vue | 3.5.x |
| 构建 | Vite | 7.3.x |
| UI 组件 | Element Plus | 2.13.x |
| 状态管理 | Pinia（+ 持久化插件） | 3.x |
| 路由 | Vue Router | 4.6.x |
| HTTP | Axios | 1.13.x |
| 富文本 | TipTap（`@tiptap/vue-3` + StarterKit / 表格 / 对齐 / 颜色等扩展） | 3.35.x |
| 公式 | KaTeX（`katex` + auto-render）| 0.18.x |
| Markdown | marked（仅导入转换）| 18.x |
| 样式 | Sass | 1.97.x |

## 目录结构

```
article_trace_front/
├── public/                  # 原样拷贝到 dist 根（含邮件 logo：/logo2.png）
├── Dockerfile               # 构建产物 → Nginx 托管
├── nginx.conf               # Nginx 配置
├── index.html
├── package.json                    # 依赖与脚本
├── vite.config.js                  # Vite 配置（代理/别名/自动导入）
└── src/
    ├── main.js                     # 应用入口（注册 Pinia / Router）
    ├── App.vue                     # 根组件
    ├── api/                        # 接口请求封装
    │   ├── article.js              #   文章相关接口
    │   ├── category.js             #   分类相关接口
    │   ├── user.js                 #   用户相关接口（含待审头像的提交）
    │   ├── agent.js                #   AI 问答 + 多会话管理 + 可用性探测
    │   ├── notification.js         #   站内通知（列表可按 system/audit/report 筛选，旧值 apply/avatar 归 audit；未读数、已读、删除）
    │   ├── apply.js                #   作者申请（提交/查询/审批）
    │   ├── avatar.js               #   头像审核（查自己的待审状态 + 站长侧列表/审批）
    │   ├── report.js               #   举报（提交 + 站长侧列表/处置）
    │   ├── review.js               #   审核中心（五类待办数的聚合）
    │   ├── checkPersonInfo.js      #   个人信息校验
    │   └── site.js                 #   站点功能开关（免登录探测：注册/评论/申请/站名/logo）
    ├── assets/                     # 静态资源
    │   ├── main.scss               #   全局样式、宣纸竹青与沉香金珀昼夜设计令牌
    │   ├── article-content.scss      #   正文排版（标题/引用/代码块/表格/图片/暗色防眩光），展示端与编辑器共用
    │   └── *.jpg / *.png           #   封面/Logo/背景图
    ├── components/                 # 公共组件
    │   ├── UserLayout.vue          #   用户中心布局（侧边栏 + header）
    │   ├── PublicLayout.vue        #   公共页外壳（Header + 居中内容容器 + 页脚）
    │   ├── PublicHeader.vue        #   公共页顶栏（Logo / 搜索 / 重置 / 主题 / 铃铛 / 用户菜单）
    │   ├── UserMenu.vue            #   用户下拉菜单（公共页与后台布局共用）
    │   ├── SearchTypeInput.vue     #   标题/作者分段搜索输入框（首页 / 详情 / 收藏共用）
    │   ├── ArticleInteractButtons.vue # 文章点赞 / 收藏胶囊按钮（顶部与文末共用）
    │   ├── LikeIcon.vue            #   点赞手绘 SVG（详情按钮与收藏卡片共用）
    │   ├── UserTypeTag.vue         #   角色标签（站长/作者/读者，支持账号管理配色变体）
    │   ├── UserCell.vue            #   审核列表用户单元格（昵称 + @登录名）
    │   ├── AppPagination.vue       #   统一分页封装（透传 Element 分页 props / 事件）
    │   ├── review/ReviewPager.vue  #   审核面板分页条（统一 10/20/50 与样式）
    │   ├── PageHeader.vue          #   页面标题栏
    │   ├── StatCard.vue            #   统计卡片
    │   ├── TopArticlesList.vue     #   热门文章榜
    │   ├── AuthorCard.vue          #   作者/站长名片（个签没填不占位；联系方式只有 email，登录名不展示——后端公开接口已不回 username）
    │   ├── InfoFormShell.vue       #   用户信息/改密表单外壳（标题复用 PageHeader）
    │   ├── SideMenuGroup.vue       #   后台/读者中心侧边栏菜单分组
    │   ├── article/ArticlePreviewDrawer.vue # 文章预览 / 历史版本抽屉（含时间线）
    │   ├── article/FormulaDialog.vue        # 插入公式对话框（实时预览）
    │   ├── article/ArticleToc.vue           # 文章目录卡片
    │   ├── article/ArticleCommentSection.vue # 文章评论区（输入/列表/分页）
    │   ├── NotificationBell.vue    #   站内通知铃铛 + 抽屉（后台与门户页共用）
    │   ├── ReportButton.vue        #   举报入口（按钮 + 理由弹窗，文章 / 评论 / 作者卡三处共用）
    │   ├── ImageCropper.vue        #   图片裁剪对话框（头像 1:1 / 封面 3:2 固定比例；正文插图自由裁剪）
    │   └── AgentChat.vue           #   文迹 AI 聊天窗（多会话，含未启用降级）
    ├── constants/                  # 与后端对齐的常量
    │   ├── role.js                 #   用户角色（站长/作者/读者）、角色文案与常用角色集合
    │   ├── articleState.js         #   文章状态、状态文案、标签配色与筛选选项
    │   ├── applyStatus.js          #   申请 / 举报记录状态与筛选值映射
    │   └── limits.js               #   长度与上传大小上限（与后端 ContentLimits 对齐）
    ├── router/
    │   └── index.js                # 路由配置（公共区/读者中心/作者后台）
    ├── stores/                     # Pinia 状态仓库
    │   ├── userInfo.js             #   用户信息（令牌不存这里）
    │   ├── category.js             #   分类列表 TTL 缓存 + 并发单飞
    │   ├── publicData.js           #   热榜 / 站长信息 TTL 缓存
    │   ├── reviewSummary.js        #   审核待办数缓存 / 单飞 / 强制刷新
    │   ├── theme.js                #   明暗主题状态（亮色/暗黑持久化）
    │   └── searchConditions.js     #   搜索条件
    ├── utils/                      # 工具函数
    │   ├── request.js              #   Axios 实例 + 拦截器（15s 超时、401/403/413 统一处理）
    │   ├── requestError.js         #   请求错误打标与统一提示（已处理错误不重复弹、超时文案）
    │   ├── session.js              #   401/403 去重标记与本地登出屏障（模块级，刷新即重置）
    │   ├── useRequestSeq.js        #   useRequestSeq / usePagedList：请求竞态守卫与分页状态
    │   ├── useReviewList.js        #   审核面板列表（分页/竞态/错误提示/筛选回首页）
    │   ├── useReviewActions.js     #   审核面板处置动作（确认/理由输入/成功提示/刷新）
    │   ├── visibilityWatch.js      #   可见性感知轮询（隐藏跳过、回前台补发、单飞）
    │   ├── loginCheck.js           #   登录页已登录跳转
    │   ├── timeCheck.js            #   时间格式化
    │   ├── auth.js                 #   个人中心分流与统一登出
    │   ├── articleDraft.js         #   未提交稿件的本地草稿（防抖写入 / 恢复提示 / 清除）
    │   ├── confirm.js              #   通用确认弹窗（站长密码、注销账号、完善资料跳转）
    │   ├── errorText.js            #   把后端的 message 取成可展示字符串（message 常是对象）
    │   ├── date.js                 #   日期处理
    │   ├── upload.js               #   图片校验（原图/产物两级上限）、裁剪口径常量、上传辅助
    │   ├── markdown.js             #   Markdown → HTML（公式段先抽占位符，顺带转义成安全 HTML）
    │   ├── mathRender.js           #   KaTeX 渲染（展示容器 + 单条公式预览）与公式段匹配规则
    │   └── validators.js           #   表单校验器（如两次密码一致）
    └── views/                      # 页面组件
        ├── public/                 # 公共区
        │   ├── login.vue           #   登录 / 注册 / 找回密码（统一入口）
        │   ├── publicHome.vue      #   公共首页（文章列表）
        │   ├── articleInfo.vue     #   文章详情页
        │   ├── readerHome.vue      #   读者个人中心布局
        │   └── AuthorApply.vue     #   申请成为作者（提交 + 查看审核状态）
        ├── user/                   # 用户/后台区
        │   ├── mainPage.vue        #   作者后台主布局（侧边栏）
        │   ├── home.vue            #   后台首页（数据统计）
        │   ├── UserInfo.vue        #   个人信息
        │   ├── UserLogo.vue        #   头像修改
        │   ├── UserResetPassword.vue # 修改密码
        │   ├── AccountManage.vue   #   账号管理（站长）
        │   ├── AvatarReview.vue    #   头像审核（站长）
        │   ├── ReportManage.vue    #   举报处理（站长）
        │   └── ReviewCenter.vue    #   审核中心（站长）：把五类审核收在一处
        ├── article/                # 文章管理区
        │   ├── ArticleCategory.vue #   分类管理
        │   └── ArticleManage.vue   #   文章管理（撰写/编辑/审核）
        └── error.vue               # 404 / 错误页
```

## 模块说明

### 路由（router/index.js）

按角色划分为三大区域：

| 路由 | 区域 | 说明 |
|---|---|---|
| `/publicHome`、`/article/:id`、`/login` | 公共区 | 无需登录访问 |
| `/reader/home`、`/reader/apply`、`/reader/favorites` | 读者中心 | 个人信息、头像、改密；申请成为作者；我的收藏 |
| `/mainPage` | 作者/站长后台 | 首页统计、文章管理、分类管理、账号管理；`/user/favorites` 我的收藏；`/review/center` 审核中心仅站长可见（`/avatar/review`、`/report/manage` 两个旧页保留路由，供直达）|

**页面标题**：每个路由带 `meta.title`，`router.afterEach` 直接把它写成浏览器标题；文章详情、门户首页、登录页、404 这几处在页面里覆盖成更具体的内容（文章标题 / 站名 / 登录·注册·重置密码）。

**路由守卫**：受保护路由带 `meta.roles`（文章/分类用 `STAFF_ROLES`，账号管理、审核中心、举报处理用 `MASTER_ROLES`，读者中心用 `ALL_ROLES`，均来自 `constants/role.js`；**未标注 `roles` 的视为公开**）。`router.beforeEach` 做两件事：未登录 → 跳 `Login?redirect=<原路径>`（登录成功后按 `redirect` 回跳）；角色不符 → 跳出错页。store 用动态 `import` 取，避免 `store → request.js → router` 的加载环。

> ⚠️ **它只管入口显隐与跳转，不是安全防线**——真正的权限判定在后端 `TokenCheck`：
> 接口默认需要登录，`@AllowAnonymous` 公开，`@RequireRole(...)` 限定角色。
> 前端 `meta.roles` 只决定页面入口与跳转，不再和后端 URL 配置共用一份清单；
> 新增/调整后端接口权限时改 Controller 方法注解，调整页面入口时改 `meta.roles`。

### 请求封装（utils/request.js）

- Axios 实例 `baseURL = /api`（`withCredentials: true`），普通请求统一 `timeout: 15000`，文章保存/头像上传单独放宽到 60 秒；开发环境由 Vite 代理转发到后端 `localhost:8080`。
- **没有请求拦截器**：令牌放在 HttpOnly Cookie 里，由浏览器自动携带，前端拿不到也不该拿。以前往 `Authorization` 头里塞 Token，等于把凭证暴露给同源 JS，XSS 一打就丢。
- 响应拦截器统一处理：**401**（未登录或会话过期）调用 `userInfoStore.clearSessionState()` 统一清用户信息与会话时长，文案按响应里的 `message.expired` 选「请先登录」或「登录已过期，请重新登录」。**只有需要登录的页面**（`meta.roles` 非空）才跳 `Login?redirect=<当前路径>`，登录成功后按 `redirect` 回跳；门户首页、文章详情这类公开页只提示、留在原地——半夜过期后早上打开首页，不该被拽去登录页。**403**（身份有效但角色不允许）只弹提示，不登出、不清草稿，同一请求路径的相同消息 800ms 内合并为一条，清会话/登录时重置。401 跳转前会派发 `auth:expired` 事件，文章管理页收到后立刻把编辑中的内容落本地草稿。去重标记在 `utils/session.js`——并发请求会同时拿到 401，不拦一下会弹一串提示、跳转多次；它刻意用模块级变量而非 pinia persist，因为必须随页面刷新重置。会话引导探测传 `skipAuthHandler`，401 由 `bootstrapSession()` 静默处理，不弹提示也不跳转。
- **调用方错误提示**：拦截器处理过的 401/403/413 会在错误上打 `handled` 标记；各页面 catch 统一用 `utils/requestError.js` 的 `notifyApiError`（已处理跳过、超时提示「请求超时，请稍后重试」、其余显示后端消息或 fallback）；确认弹窗链用 `handleActionError` 统一区分取消与接口异常。业务码 `code !== 0` 仍由调用方按 `errorText` 展示。
- **登录到期提醒**：铃铛轮询 `/notification/unreadCount` 的响应带 `expiresIn`；后端在剩余 6h / 1h 时各发一条「【登录提醒】」站内信（每 token 每档一次），前端在剩余 10 分钟内再弹一次一次性警告。这样即使没看铃铛，也不会在毫无准备的情况下被登出。
- **编辑器里的剩余时间**：`NotificationBell` 把 `expiresIn` 写进 `stores/session.js`（不额外轮询），`SessionExpiryChip` 在剩余 ≤10 分钟时显示「登录剩余 N 分钟」，≤3 分钟变警示色。它挂在**文章编辑抽屉底部**与**站长审核预览弹窗的 meta 行**——写长文、审长稿时不会错过那个 8 秒就消失的浮层提示；剩余时间到期后仍走「本地草稿 + 登录回跳」的兜底。

### 登录态判断

前端**没有令牌可看**，只能问后端：`userInfoStore.bootstrapSession()` 用 `skipAuthHandler` 方式请求 `/user/userInfo`，Cookie 有效则恢复/刷新整份用户信息，401 静默清会话；App 启动、受保护路由守卫、门户页共用同一次单飞请求（30s 内不重复探测）。`localStorage.userInfo` 只用于快速渲染、避免刷新时闪一下未登录态，**不作鉴权依据**；即使 localStorage 被清空，Cookie 仍有效时也能由引导恢复。

- **跨标签同步**：监听 `storage` 事件同步 `userInfo`，登录分支先作废本页在途请求；其他标签登出/改资料后本页即时更新，换账号或受保护页面登录态丢失时回公共页。
- **刷新时机**：窗口重新聚焦/回到前台时按 60s 最小间隔刷新，刷新后再次校验当前受保护路由权限；通知轮询发现新增通知时刷新用户信息并派发 `auth:user-refreshed`；头像页/作者申请页/资料页据此同步待审状态，且不覆盖正在选图或输入中的内容；资料修改返回 `PENDING` 时保留用户输入并展示待审提示，不用旧值回填，同时静默刷新已生效字段。
- **登出**：`logout()` 先清本地并写入本地登出屏障，服务端登出用 `keepalive` fetch 通知（3 秒超时）；服务端未确认时屏障阻止刷新/引导凭旧 Cookie 自动恢复，直到显式登录成功清除屏障。`userInfoStore.sessionReady` 标识会话引导是否有结论，公开页铃铛等依赖登录态的请求等它完成再挂载。
- **归属判断**：文章/分类接口返回 `createUser`（创建人 id），前端编辑/历史/删除权限与评论删除判断统一使用 id，不再依赖会变化的 `nickname`。

### 状态管理（stores/）

| 仓库                 | 用途                                                                                                                                                                     |
| ------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `userInfo`         | 当前登录用户信息（**仅展示字段，不含凭证**）。`bootstrapSession()` 统一会话引导（单飞 + 30s 内复用，401 静默清会话）；`refreshUserInfo({maxAge})` 拉整份并带请求序号防旧响应回写，成功后派发 `auth:user-refreshed`；`fetchUserInfo()` 强制拉整份（登录 / 改资料）；`syncFromStorage()` 响应跨标签 `storage` 同步；`refreshUserLogo({maxAge})` 只刷新头像三个字段并可复用近期整份结果；`beginLogin()` 重置登录后的探测缓存与在途请求；`sessionReady` 表示会话引导已有结论且不持久化；`clearSessionState()` 统一清 userInfo + 会话时长，401/登出/改密共用。其中 `signature`（个签）只有作者与站长有，**改资料页靠它回填**——store 缺了就会出现「个签打开是空的」 |
| `theme`            | 明暗主题：`isDark` + `toggleTheme()`，持久化到 localStorage（key `article_trace_theme`），直接切 `<html>` 的 `dark` 类                                                                   |
| `searchConditions` | 跨页面搜索条件                                                                                                                                                                |

### 明暗主题（昼夜切换）

`<html>` 上的 `dark` 类是唯一开关；两套令牌：亮色「宣纸竹青」、暗色「沉香金珀」（主色换成金箔流金）。

- **状态与入口**：`stores/theme.js` 只存 `isDark`；入口是门户页与文章详情页的圆形按钮、后台顶栏铃铛左侧的按钮，图标随状态在 `Sunny` / `Moon` 间换。
- **防闪烁**：`index.html` 里有一段内联脚本，在应用启动前读 localStorage 并先补上 `.dark`——晚一步就会先闪一帧亮色。`main.js` 另外引入 `element-plus/theme-chalk/dark/css-vars.css`。
- **令牌**：`main.scss` 的 `:root` 定义亮色，`html.dark` 覆盖同一批 `--at-*`；同时把 `--el-bg-color`、`--el-text-color-*`、`--el-border-color-*`、`--el-fill-color-*` 映射到 `--at-*`，没单独定制的 Element 组件自动接轨。新增的令牌：`--at-bg-aside` / `--at-bg-header`、`--at-row-hover`、`--at-text-inverse`、`--at-banner-master`、`--at-rank-top3-bg` / `--at-rank-top3-color`、`--at-shadow-card` / `--at-shadow-dropdown`、`--at-focus-ring` / `--at-segmented-bg` / `--at-segmented-shadow`、`--at-stat-*`（统计卡图标）、`--at-uncategorized-*`（未分类标签）、`--at-status-*`（文章状态徽章）、`--at-img-filter`、`--at-logo-filter`。
- **必须用令牌**：主色原先带的 `!important` 已全部去掉——它会让 `html.dark` 的覆盖失效。亮色令牌写在 `html:root`（比 Element 的 `:root` 多一个元素选择器，开发模式下按需样式晚注入也压不回去），暗色隔在后面的 `html.dark` 里；之后新增样式一律写 `--at-*`，别再硬编码色值，否则暗色下会留白块。
- **正文与图片**：`article-content.scss` 给正文插图默认加 `--at-img-filter`（暗色轻微压暗），悬停恢复原画；全站 Logo 用 `--at-logo-filter` 反色。

### AI 问答（AgentChat.vue）

悬浮式聊天窗（挂载于 `publicHome`），支持多会话管理：

- **流式问答**：`api/agent.js` 的 `askAgentStream` 用 fetch + SSE，回调 `session` / `articles` / `delta` / `error` / `done` 事件。
- **多会话**：头部提供「新建会话」与「历史会话」入口；历史列表调 `GET /agent/sessions`，切换会话调 `GET /agent/sessions/{id}/messages` 加载记录，删除调 `DELETE /agent/sessions/{id}`。
- **会话 ID**：首次提问不带 `sessionId`，后端通过 SSE `session` 事件回传新建的会话 ID，前端保存后，后续提问带上以维持多轮上下文。
- **可用性探测与降级**：首次展开聊天窗时才调用 `GET /agent/health`（5 秒超时，成功结果在当前会话内复用；失败不缓存，下次打开可重试），要同时满足 `enabled`（后端总开关 `rpc.agent.enabled`）与 `ok`（agent 上报的 LLM 可用性）才认为问答可用——只看 `enabled` 会在「搜索可用、没跑生成模型」的部署上让入口亮着却一问就报错。不可用时窗口**照常渲染**，仅内容区提示「暂未启用 AI 功能」并隐藏操作按钮与输入框；探测用原生 `fetch` 而非 axios 实例，避免未登录时的 401 触发全局登出跳转。

### 站内通知（NotificationBell.vue）

站内信在三处出现：后台布局 `UserLayout`（被 `readerHome` 与 `mainPage` 复用），以及门户页 `publicHome`、`articleInfo`。

- **铃铛 + 未读角标**：挂载时拉一次 `GET /notification/unreadCount`，未读为 0 时隐藏角标；
- **实时提醒**：每 60 秒轮询一次未读数，页面隐藏时跳过、回到前台立即补一次，轮询与手动刷新共用单飞；收到 `auth:expired` 停止轮询。出现新增时轻提示（首次加载不提示，避免刚进页面就弹）；抽屉列表也带请求序号，迟到的旧响应不会覆盖当前筛选/分页；
- **登录到期检查**：轮询响应里的 `expiresIn` 是会话剩余秒数；后端在剩余 6h / 1h 时各发一条「【登录提醒】」站内信（每 token 每档一次），前端在剩余 ≤10 分钟时再弹一次警告；
- **抽屉列表**：点击铃铛打开 `el-drawer`，调 `GET /notification/list` 分页展示，可按类型筛选（全部 / 系统 / 作者申请 / 头像审核 / 举报）；
- **已读**：点击单条调 `PATCH /notification/read/{id}`，角标即时递减；「全部已读」调 `PATCH /notification/readAll`；
- **删除**：单条调 `DELETE /notification/{id}`，删掉当前页最后一条时自动回退一页；
- **展示规则**：`senderId === -1` 为系统通知，本期不做业务跳转。

**外观由使用方决定**：组件通过作用域插槽暴露 `open` / `unread`——不传插槽时用默认图标样式（后台布局），
传插槽可换成其他控件（门户页用圆形按钮，与旁边的搜索/重置保持一致）。

> **抽屉样式必须放在非 scoped 的 `<style>` 块里**：`el-drawer` 的内容会 teleport 到 `body`，
> scoped 选择器命中不到。文件里因此有两个 style 块——铃铛用 scoped，抽屉用独立 class 限定。

### 举报（ReportButton.vue）

举报入口在**三处**：文章详情页标题下方（举报文章，独占一行、靠外侧）、每条评论的操作区（举报评论）、侧栏作者卡底部（举报作者）。
三处的差异只有 `targetType` 与 `targetId`，其余（理由上限、未登录跳转、自己不能举报自己）全一样，所以收在一个组件里。

- **未登录**：提示「请先登录后再举报」并跳登录页——后端也会拒，但让用户先看到原因更省事；
- **不举报自己**：调用方知道归属人时传 `ownerId`，与当前用户相等时按钮直接不渲染（后端也再挡一道）；
- **重复举报**：由后端判定（`(举报人, 对象类型, 对象 id)` 唯一索引），前端如实显示后端返回的原因；
- **理由**：几个常见项做成一键填入的标签，也可自己写，上限 200 字。

> 作者卡通过 `actions` 插槽接收这个按钮——卡片本身仍然只负责展示，不认得「举报」这件事（与 `NotificationBell` 的插槽同一个理由）。

### 读者互动（点赞 / 收藏）

- **接口**：`api/interaction.js`（`PUT / DELETE /article/{id}/like`、`PUT / DELETE /article/{id}/favorite`、`GET /user/favorites`）。
- **详情页按钮（`articleInfo.vue`）**：元信息栏右侧、举报按钮左边是「点赞 / 收藏」两个胶囊按钮 + 全站计数；已登录点击**乐观更新**（先切颜色和数字，失败回滚并提示），请求在飞时当前按钮显示 loading、两个互动按钮一起置灰防连点（`useActionGuard` 单锁）；同路由切换文章时重置按钮锁并按文章 id / 加载轮次作废旧文章的在途响应，避免覆盖新文章状态；未登录不跳页，弹提示并内嵌「去登录」链接（带 `href` 与 `redirect` 回当前页，可 Tab 聚焦 / 新标签打开，提示不自动消失）。从「我的收藏」进入详情时按接口返回的 `liked / favorited` 初始化状态。
- **我的收藏页（`MyFavorites.vue`；读者中心 `/reader/favorites`、作者/站长个人中心 `/user/favorites`，共用同一组件与接口，各角色菜单都有入口）**：搜索框照抄门户页的「标题 / 作者切换 + 输入框 + 查询 / 重置」，走服务端过滤（`search / searchType`），回车或点查询回到第 1 页；列表展示封面、标题、分类、作者、阅读数、点赞数、收藏数、发布日期、收藏时间，「阅读」跳详情，「取消收藏」成功后按当前查询重新拉取（总数与分页以服务端为准），当前页删空时回退一页；加载中不渲染空态/列表/分页，空态按**已提交的关键词**区分「一条收藏都没有」与「搜索无结果（带清空搜索按钮）」。

### 正文时光机（文章管理 · 预览抽屉）

文章列表每行多了「历史」按钮：**只对本人文章、且该文已发布过（`contentVersion > 0`）** 才出现。

- 复用「文章预览」抽屉，加 `historyMode`：顶部是版本下拉（`v3 · 标题 · 时间`，当前发布版标「当前」），内容只读；
- **只读**：不提供恢复按钮；抽屉底部只留提示「回滚请把内容复制出来重新编辑、送审」，避免借历史绕过审核；
- 历史最多保留 10 版（服务端在通过时收缩窗口），更早的版本不再出现在下拉里；
- 普通预览不显示下拉；抽屉关闭即退出历史模式，不残留状态。

### 图片裁剪（ImageCropper.vue）

头像与封面共用固定比例模式：**头像 1:1、封面 3:2**（封面比例对齐首页列表卡的 180×120，裁完不再靠 CSS 二次切图）。选图后立刻开裁，**提交的是裁剪产物**，后端一行没改。

- 固定比例模式是手写 canvas（不引 cropper 依赖）：pointer 拖拽 + 滚轮/滑块缩放、默认「最大居中」，导出 JPEG（头像 512²、封面宽 ≤1600）
- **正文插图使用自由裁剪模式**（`openFree`）：整张图按 contain 铺在画布上，拖动裁剪框移动、拖四角/四边手柄缩放，可「重置选区」；导出选区对应原图像素，最长边 ≤1600，统一输出 JPEG（透明垫白），再交给 `compressBodyImage` 走原有单张 / 总量限额
- **正文插图链路统一入口**：工具栏选图、粘贴、拖入都进入 `TipTapEditor.insertImages`；先校验图片类型（JPG / PNG / GIF / BMP / WEBP）、排除 SVG 且原图 ≤20MB，通过校验的非 GIF 图片逐张弹出裁剪框（标题带 `1/3` 进度）
- 多张待裁图片同时存在时显示「全部跳过」：当前及后续全部按原图压缩插入，不再弹框；「使用原图」只跳过当前一张，「取消」不插入当前一张；GIF 跳过裁剪直接插入（避免被 canvas 拍成静态图）
- 用 `createImageBitmap(file, {imageOrientation:'from-image'})` 绘制，**把手机竖拍的 EXIF 方向烘焙进像素**——顺带绕开「后端 `ThumbnailUtil` 不处理 EXIF、缩略图可能躺倒」
- 导出必须包成**带扩展名的 `File`**（`blobToImageFile`）：后端按扩展名决定对象名，直接塞 Blob 会得到 `filename=blob` 而保存失败
- **两级上限**：头像 / 封面原图 ≤ 10MB（图不进服务器，只在浏览器里解码）、产物 ≤ 2MB（`UserController` 判的是 `>=`，前端同口径）；正文插图沿用 `utils/bodyImages.js` 的原图 20MB / 单张 base64 400KB / 总量 5MB / 最多 15 张限额

### 页面视图（views/）

| 页面                      | 功能                                                                                                                                                                                                                                                    |
| ----------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `publicHome.vue`        | 文章公开列表（分类筛选 / 搜索 / 热门 Top10 / 站内通知铃铛，未登录不显示）                                                                                                                                                                                                          |
| `articleInfo.vue`       | 文章详情 + 评论 + 站内通知铃铛。标题下方元信息栏左侧放置分类标签、作者、发布日期与阅读数，右侧是「点赞 / 收藏」按钮（带全站计数）与「举报文章」。正文到手先撤主区遮罩，作者卡资料随文章详情内联（不再单独请求 `/user/writerInfo`），公式/目录延后一帧渲染；评论区有独立 loading。**阅读辅助**：正文自动生成目录、顶部阅读进度条、代码块右上角「复制」按钮 |
| `MyFavorites.vue`       | 我的收藏（读者中心 `/reader/favorites` 与作者/站长个人中心 `/user/favorites` 共用）：按收藏时间倒序的分页列表，可按标题 / 作者搜索收藏范围内的文章，可就地取消收藏或跳详情，空态分「还没有收藏」与「搜索无结果」两种 |
| `login.vue`             | 登录 / 注册 / 找回密码（注册与找回密码的图形码走弹窗，登录的图形码内联）。**账号 / 密码口径与后端一致**：用户名 1–15、密码 1–72、都不允许空白（前端在注册 / 改密 / 找回三处校验；**登录输入框不拦空格**，兼容早期注册的历史账号）                                                                                                                     |
| `readerHome.vue`        | 读者中心布局（复用 `UserLayout`，含站内通知）                                                                                                                                                                                                                         |
| `mainPage.vue`          | 后台侧边栏布局（复用 `UserLayout`，含站内通知）                                                                                                                                                                                                                        |
| `UserInfo.vue`          | 用户信息查看与修改。昵称与**个性签名**都走内容规则：格式类就地报错；命中内容规则时接口仍回 `code=0`，按 `data.status=PENDING` 提示「已提交审核」并保留用户输入/展示待审提示，不用尚未生效的旧值回填；成功改名后 7 天内不能再改，**昵称与个签共用一个锁定期**。个性签名**只对作者与站长展示**，读者看不到这一项，后端也会丢弃读者提交的签名                                                                                   |
| `UserLogo.vue`          | 头像提交与重置（读者端与后台端共用）。待审期间头像框打上「审核中」角标、上传与重置按钮锁住，并展示待审或上次被拒的理由。**站长自己的头像免审核**，提交即生效，提示文案也按角色区分（提交与重置后都调 store 的 `refreshUserLogo()` 回写，顶栏随之更新）选图后先按 **1:1** 裁剪（`ImageCropper`），提交的是裁剪产物；动图跳过裁剪                                                           |
| `UserResetPassword.vue` | 修改密码                                                                                                                                                                                                                                                  |
| `AvatarReview.vue`      | 头像审核（站长）：缩略图点开看原图、通过/拒绝，拒绝弹窗收理由                                                                                                                                                                                                                       |
| `ReportManage.vue`      | 举报处理（站长）：按状态筛举报，「查看」跳到被举报对象、「删评论 / 下架」调各自既有的接口处置内容，「处置 / 驳回」只改举报记录。**内容处置与举报标记是两步**，页面按钮文案照这个事实写                                                                                                                                                      |
| `ReviewCenter.vue`      | **审核中心（站长）**：左侧五类待办列表（带角标 + 合计，计数来自 `GET /review/summary`），右侧对应面板。**资料审核（`ProfileReviewPanel.vue`：昵称命中内容规则才会进队列，通过写回用户并起 7 天锁定期）也是新拆的**，头像与举报直接复用原有页面组件。**文章驳回必须填理由**（弹窗 textarea，理由会展示给作者，作者改完可重投）；**通过 / 驳回都会带上当前行的 `version`**，作者在审阅期间改过稿时后端会拒绝并提示刷新 |
| `home.vue`              | 后台数据统计。**「我的发布」只算本人已发布**（草稿、待审、已驳回都不计；作者卡的「发布文章」同源同口径），来自 `GET /user/userInfo` 的 `articlesTotal`；「全站文章 / 审核通过 / 驳回」来自 `GET /article/count`，是**全站**口径，两组数不能互相印证                                                                                        |
| `ArticleManage.vue`     | 文章撰写、编辑、删除、审核。**未提交的稿子有本地草稿兜底**：编辑中防抖 2s 把标题/分类/正文写进 localStorage，刷新或关页后，下次**点「添加文章」**会问「X 分钟前有一份未提交的草稿，恢复？」（恢复 / 丢弃）——**点「修改」不弹**，草稿留着不丢；保存成功或确认关闭抽屉时清除；封面是本地 File 存不下来，恢复时需重选                                                                       |
| `ArticleCategory.vue`   | 分类增删改查                                                                                                                                                                                                                                                |
| `AuthorApply.vue`       | 申请成为作者（提交申请 + 查看审核状态）；用户信息刷新后自动重查申请状态，审核通过后页面身份自动更新                                                                                                                                                                 |
| `AccountManage.vue`     | 账号管理（站长）：账号列表、改角色、注销账号；作者申请审批统一走审核中心，不再保留旧申请卡片                                                                                                                                                                                                  |

## 启动与构建

```bash
cd article_trace_front

# 安装依赖（npm 或 bun）
npm install        # 或 bun install

# 开发模式（热更新，Vite 代理 /api → localhost:8080）
npm run dev        # 或 bun run dev

# 生产构建（产物在 dist/）
npm run build      # 或 bun run build

# 本地预览构建产物
npm run preview
```

