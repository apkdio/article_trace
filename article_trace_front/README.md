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
| 富文本 | @vueup/vue-quill | 1.2.x |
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
    │   ├── notification.js         #   站内通知（列表可按 system/apply/avatar/report 筛选、未读数、已读、删除）
    │   ├── apply.js                #   作者申请（提交/查询/审批）
    │   ├── avatar.js               #   头像审核（查自己的待审状态 + 站长侧列表/审批）
    │   ├── report.js               #   举报（提交 + 站长侧列表/处置）
    │   ├── review.js               #   审核中心（四类待办数的聚合）
    │   ├── checkPersonInfo.js      #   个人信息校验
    │   ├── confirmDeleteAccount.js #   账号注销确认
    │   └── site.js                 #   站点功能开关（免登录探测：注册/评论/申请/站名/logo）
    ├── assets/                     # 静态资源
    │   ├── main.scss               #   全局样式、宣纸竹青与沉香金珀昼夜设计令牌
    │   ├── quill-content.scss      #   正文排版（对齐/缩进/字号/引用/代码块/表格/暗色防眩光）在展示侧的样式
    │   └── *.jpg / *.png           #   封面/Logo/背景图
    ├── components/                 # 公共组件
    │   ├── UserLayout.vue          #   用户中心布局（侧边栏 + header）
    │   ├── UserTypeTag.vue         #   角色标签（站长/作者/读者）
    │   ├── PageHeader.vue          #   页面标题栏
    │   ├── StatCard.vue            #   统计卡片
    │   ├── TopArticlesList.vue     #   热门文章榜
    │   ├── AuthorCard.vue          #   作者/站长名片（个签没填不占位；联系方式只有 email，登录名不展示——后端公开接口已不回 username）
    │   ├── InfoFormShell.vue       #   用户信息/改密表单外壳
    │   ├── NotificationBell.vue    #   站内通知铃铛 + 抽屉（后台与门户页共用）
    │   ├── ReportButton.vue        #   举报入口（按钮 + 理由弹窗，文章 / 评论 / 作者卡三处共用）
    │   ├── ImageCropper.vue        #   图片裁剪对话框（头像 1:1 / 封面 3:2 共用）
    │   └── AgentChat.vue           #   文迹 AI 聊天窗（多会话，含未启用降级）
    ├── router/
    │   └── index.js                # 路由配置（公共区/读者中心/作者后台）
    ├── stores/                     # Pinia 状态仓库
    │   ├── userInfo.js             #   用户信息（令牌不存这里）
    │   ├── theme.js                #   明暗主题状态（亮色/暗黑持久化）
    │   └── searchConditions.js     #   搜索条件
    ├── utils/                      # 工具函数
    │   ├── request.js              #   Axios 实例 + 拦截器（401 自动登出）
    │   ├── session.js              #   401 去重标记（模块级，刷新即重置）
    │   ├── loginCheck.js           #   登录状态校验
    │   ├── timeCheck.js            #   时间格式化
    │   ├── auth.js                 #   登录态判断（配合 UserLayout）
    │   ├── articleDraft.js         #   未提交稿件的本地草稿（防抖写入 / 恢复提示 / 清除）
    │   ├── confirm.js              #   通用确认弹窗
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
| `/reader/home`、`/reader/apply` | 读者中心 | 个人信息、头像、改密；申请成为作者 |
| `/mainPage` | 作者/站长后台 | 首页统计、文章管理、分类管理、账号管理；`/review/center` 审核中心仅站长可见（`/avatar/review`、`/report/manage` 两个旧页保留路由，供直达）|

**页面标题**：每个路由带 `meta.title`，`router.afterEach` 直接把它写成浏览器标题（**不加站点后缀**，`index.html` 里留一个兜底标题）；文章详情、门户首页、登录页、404 这几处在页面里覆盖成更具体的内容（文章标题 / 站名 / 登录·注册·重置密码）——页面挂载在 `afterEach` 之后，所以页面写的标题天然赢。

**路由守卫**：受保护路由带 `meta.roles`（文章/分类 `[0,1]`，账号管理、审核中心、举报处理 `[0]`，读者中心 `[0,1,2]`；**未标注 `roles` 的视为公开**）。`router.beforeEach` 做两件事：未登录 → 跳 `Login?redirect=<原路径>`（登录成功后按 `redirect` 回跳）；角色不符 → 跳出错页。store 用动态 `import` 取，避免 `store → request.js → router` 的加载环。

**审核中心的底色**：与文章管理 / 分类管理一致——外层 `.router-content` 用默认卡片底（`--at-bg-card`）与边框；左侧类型栏用 `--at-bg-stat`，右侧面板不上色、只留边框，内嵌表格沿用站内口径（行 `--at-bg-card`、表头 `--at-bg-stat`、悬浮 `#f9f7f2`）。**进入页面沿用全局 `fadeIn`**（整页上移 10px + 淡入，与文章管理 / 分类管理同一个动画），左右面板切换则走 `panel-fade-in`（4px / 180ms）。

> ⚠️ **它只管入口显隐与跳转，不是安全防线**——真正的权限判定在后端 `TokenCheck`（`spring.tokenCheck.notAllowUrl`）。
> 两边是**同一份权限的两面**：改 `meta.roles` 必须同步后端 `notAllowUrl`（四份配置）与 `TokenCheckTest` 矩阵，
> 否则会出现「页面放行、接口 401」或反向闪跳。本文件守卫的注释与 `TokenCheck.blocked` 的 javadoc 互留了指针。

### 请求封装（utils/request.js）

- Axios 实例 `baseURL = /api`（`withCredentials: true`），开发环境由 Vite 代理转发到后端 `localhost:8080`。
- **没有请求拦截器**：令牌放在 HttpOnly Cookie 里，由浏览器自动携带，前端拿不到也不该拿。以前往 `Authorization` 头里塞 Token，等于把凭证暴露给同源 JS，XSS 一打就丢。
- 响应拦截器统一处理：**401**（未登录或会话过期）清除用户信息，文案按响应里的 `message.expired` 选「请先登录」或「登录已过期，请重新登录」。**只有需要登录的页面**（`meta.roles` 非空）才跳 `Login?redirect=<当前路径>`，登录成功后按 `redirect` 回跳；门户首页、文章详情这类公开页只提示、留在原地——半夜过期后早上打开首页，不该被拽去登录页。**403**（身份有效但角色不允许）只弹提示，不登出、不清草稿。401 跳转前会派发 `auth:expired` 事件，文章管理页收到后立刻把编辑中的内容落本地草稿。去重标记在 `utils/session.js`——并发请求会同时拿到 401，不拦一下会弹一串提示、跳转多次；它刻意用模块级变量而非 pinia persist，因为必须随页面刷新重置。
- **登录到期提醒**：铃铛轮询 `/notification/unreadCount` 的响应带 `expiresIn`；后端在剩余 6h / 1h 时各发一条「【登录提醒】」站内信（每 token 每档一次），前端在剩余 10 分钟内再弹一次一次性警告。这样即使没看铃铛，也不会在毫无准备的情况下被登出。

### 登录态判断

前端**没有令牌可看**，只能问后端：`/user/loginCheck` 返回用户信息即已登录，401 即失效。
`localStorage.userInfo` 里的用户名只用于快速渲染、避免刷新时闪一下未登录态，**不作鉴权依据**。

> **store 是持久化的，所以页面加载时必须回写一次**：`App.vue` 挂载时若本地有用户名，就调 `fetchUserInfo()`。
> 不回写的话，换过头像（或被站长审核通过）、改过昵称之后，刷新页面看到的仍是 localStorage 里的旧值，非要登出再登录才更新。
> 拉**整份**而不是只拉头像，是因为 `nickname` 还被拿来判断归属（自己的文章 / 分类 / 评论）——
> 停在旧值会让「自己的东西」被判成别人的（如看不到自己文章的编辑按钮）。

### 状态管理（stores/）

| 仓库 | 用途 |
|---|---|
| `userInfo` | 当前登录用户信息（**仅展示字段，不含凭证**）。`fetchUserInfo()` 拉整份（登录 / 改资料 / 应用启动）；`refreshUserLogo()` 只刷新头像三个字段（头像页提交与重置）。其中 `signature`（个签）只有作者与站长有，**改资料页靠它回填**——store 缺了就会出现「个签打开是空的」|
| `theme` | 明暗主题：`isDark` + `toggleTheme()`，持久化到 localStorage（key `article_trace_theme`），直接切 `<html>` 的 `dark` 类 |
| `searchConditions` | 跨页面搜索条件 |

### 明暗主题（昼夜切换）

`<html>` 上的 `dark` 类是唯一开关；两套令牌：亮色「宣纸竹青」、暗色「沉香金珀」（主色换成金箔流金）。

- **状态与入口**：`stores/theme.js` 只存 `isDark`；入口是门户页与文章详情页的圆形按钮、后台顶栏铃铛左侧的按钮，图标随状态在 `Sunny` / `Moon` 间换。
- **防闪烁**：`index.html` 里有一段内联脚本，在应用启动前读 localStorage 并先补上 `.dark`——晚一步就会先闪一帧亮色。`main.js` 另外引入 `element-plus/theme-chalk/dark/css-vars.css`。
- **令牌**：`main.scss` 的 `:root` 定义亮色，`html.dark` 覆盖同一批 `--at-*`；同时把 `--el-bg-color`、`--el-text-color-*`、`--el-border-color-*`、`--el-fill-color-*` 映射到 `--at-*`，没单独定制的 Element 组件自动接轨。新增的令牌：`--at-bg-aside` / `--at-bg-header`、`--at-row-hover`、`--at-text-inverse`、`--at-banner-master`、`--at-rank-top3-bg` / `--at-rank-top3-color`、`--at-shadow-card` / `--at-shadow-dropdown`、`--at-img-filter`、`--at-logo-filter`。
- **必须用令牌**：主色原先带的 `!important` 已全部去掉——它会让 `html.dark` 的覆盖失效。亮色令牌写在 `html:root`（比 Element 的 `:root` 多一个元素选择器，开发模式下按需样式晚注入也压不回去），暗色隔在后面的 `html.dark` 里；之后新增样式一律写 `--at-*`，别再硬编码色值，否则暗色下会留白块。
- **正文与图片**：`quill-content.scss` 给正文插图默认加 `--at-img-filter`（暗色轻微压暗），悬停恢复原画；全站 Logo 用 `--at-logo-filter` 反色。

### AI 问答（AgentChat.vue）

悬浮式聊天窗（挂载于 `publicHome`），支持多会话管理：

- **流式问答**：`api/agent.js` 的 `askAgentStream` 用 fetch + SSE，回调 `session` / `articles` / `delta` / `error` / `done` 事件。
- **多会话**：头部提供「新建会话」与「历史会话」入口；历史列表调 `GET /agent/sessions`，切换会话调 `GET /agent/sessions/{id}/messages` 加载记录，删除调 `DELETE /agent/sessions/{id}`。
- **会话 ID**：首次提问不带 `sessionId`，后端通过 SSE `session` 事件回传新建的会话 ID，前端保存后，后续提问带上以维持多轮上下文。
- **可用性探测与降级**：挂载时调用 `GET /agent/health`，要同时满足 `enabled`（后端总开关 `rpc.agent.enabled`）与 `ok`（agent 上报的 LLM 可用性）才认为问答可用——只看 `enabled` 会在「搜索可用、没跑生成模型」的部署上让入口亮着却一问就报错。不可用时窗口**照常渲染**，仅内容区提示「暂未启用 AI 功能」并隐藏操作按钮与输入框；探测用原生 `fetch` 而非 axios 实例，避免未登录时的 401 触发全局登出跳转。

### 站内通知（NotificationBell.vue）

站内信在三处出现：后台布局 `UserLayout`（被 `readerHome` 与 `mainPage` 复用），以及门户页 `publicHome`、`articleInfo`。所以收在一个组件里。
复制两份的话，轮询逻辑一旦不一致就会出现「一边响一边不响」。

- **铃铛 + 未读角标**：挂载时拉一次 `GET /notification/unreadCount`，未读为 0 时隐藏角标；
- **实时提醒**：每 60 秒轮询一次未读数，出现新增时轻提示（首次加载不提示，避免刚进页面就弹）；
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

### 图片裁剪（ImageCropper.vue）

头像与封面共用同一个裁剪对话框：**头像 1:1、封面 3:2**（封面比例对齐首页列表卡的 180×120，裁完不再靠 CSS 二次切图）。选图后立刻开裁，**提交的是裁剪产物**，后端一行没改。

- 实现是手写 canvas（不引 cropper 依赖）：pointer 拖拽 + 滚轮/滑块缩放、默认「最大居中」，导出 JPEG（头像 512²、封面宽 ≤1600）
- 用 `createImageBitmap(file, {imageOrientation:'from-image'})` 绘制，**把手机竖拍的 EXIF 方向烘焙进像素**——顺带绕开「后端 `ThumbnailUtil` 不处理 EXIF、缩略图可能躺倒」
- 导出必须包成**带扩展名的 `File`**（`blobToImageFile`）：后端按扩展名决定对象名，直接塞 Blob 会得到 `filename=blob` 而保存失败
- **两级上限**：原图 ≤ 10MB（图不进服务器，只在浏览器里解码）、产物 ≤ 2MB（`UserController` 判的是 `>=`，前端同口径）；动图（GIF）跳过裁剪直接用原图，否则会被 canvas 拍成静态图

> 二期才能做的是「对**已存在**的封面 / 头像重新裁剪」：存量图走预签名 URL（另一个 origin），canvas 一读即被污染，得先给对象存储开 CORS。

### 正文：Markdown 导入、公式、字号档位

这几件事都**不改存储格式**：正文仍是 HTML，后端与 jsoup 白名单一行未动（只读表格块也过得了白名单，用例 `RichTextCleanerTableTest`）。

- **Markdown 导入**：工具栏「M↓」→ 粘贴 → 转成正文（`utils/markdown.js`，`marked` + 公式段先抽占位符，否则公式里的 `_` `*` `\` 会被当排版标记）。两个按钮：插入到光标处 / 替换整篇正文；**插入时按内容类型分流**——单段行内内容直接接在光标处、不切断当前行；标题 / 列表 / 引用 / 代码块 / 多段先断行再整块插入（代码块不会再把所在行整行套成代码块），插入后光标停在内容末尾。**插入完会清掉光标的行内格式**（行内代码 / 加粗 / 颜色等），否则继续输入会仍留在 `` `...` `` 里；标题 / 列表 / 代码块这类块级格式保留。光标停在**行内代码的右边缘**时（刚插入完、或从代码里左移再右移回来）也按「代码外」输入——Quill 默认继承左边字符的格式，不移出就会重新变成 code；这条规则挂在 `selection-change` 上，判的是「左边是 code、右边那个字符不是 code」，代码内部输入仍是 code转换结果仍会过后端白名单
- **公式**：工具栏「∑」→ 写 LaTeX，**对话框里实时预览** → 插入。块级 `$$..$$`、行内 `\(..\)`
- **字号 6 档**：14 / 16 / 18 / 20 / 24 / 28px，class 驱动（`ql-size-14px` …）——后端白名单已放行 `class`，所以**后端零改动**；档位值在 `ArticleManage.vue` 的 `SIZE_OPTIONS` 与 `assets/quill-content.scss` 两处，必须成对改
- **工具栏怎么接**：配置走 `quill-editor` 的 **`:toolbar` prop**（传对象时它会被原样当作 `modules.toolbar`，`container` + `handlers` 都挂这），**不要塞给 `:modules`**——那个 prop 是「按 `{name, module}` 注册第三方模块」的意思，传配置会让 `new Quill()` 直接起不来：编辑区空白、控制台报 `The quill editor hasn't been instantiated yet`。**下拉的文案只能靠 `[data-value]` 的 CSS**：`toolbar.js` 的 `addSelect` 会把配置项直接当 `<option>` 的 `value`，**只认字符串**——写 `{value, label}` 会得到 `value="[object Object]"` 且没有文字，每一项都落到 snow 兜底的 `content:'Normal'`（表现为「字号全是 normal」「像是有两个字号工具」）。所以档位写纯字符串（`['14px', …, false]`），文案在 `ArticleManage.vue` 的样式块里按 `[data-value]` 补（含中文标题 1–4、「未设值 = 正文」），**档位值要与脚本里的 `SIZE_OPTIONS` 一致**。另外 Quill 自己给 `formula` / `clean` 画了 SVG（`ui/icons.js`），**别再叠 `::before` 字符**（只有 `markdown` 需要自己画）；按钮的悬浮说明也要自己加（`applyToolbarTitles()`）
- **正文图片（阶段 0：base64 限额）**：图片仍是 base64 内联，但工具栏「图片」、粘贴、拖拽三个入口统一走 `utils/bodyImages.js` 的 `compressBodyImage`：最长边 1600，按 0.85 → 0.75 → 0.65 逐档导出 WebP（浏览器不支持则回退 JPEG），压到单张 400KB（base64）以内；原图已在 400KB 内不重压（不把截图压糊）；GIF 会被 canvas 拍成静态图，所以不压缩、只校验大小；SVG 直接拒绝。单篇上限 5MB / 15 张，插入前拦截；编辑器底部显示「图片 N 张 · 合计 X MB / 5MB」，到 80% 变黄；保存前再统计一次，超限不发请求。粘贴 / 拖拽挂在编辑器**外层容器**的捕获阶段，先于 Quill 自己的 `paste` 处理，否则会再插一份原始 base64。**数字要与后端 `BodyImageLimits` 保持一致**。
- **拖拽落点**：Quill 1.3 没有 drop 处理，拖入的图片统一插到当前光标处，不按落点坐标换算。
- **字数统计**：编辑器底部常驻「字数 N」——去掉标签与空白后的字符数，中英文都按字符计、emoji 按 1 个；与图片用量（「图片 N 张 · 合计 X MB / 5MB」）共用同一条 footer。
- **版本冲突提前提示**：编辑抽屉与审核列表共用 `utils/versionWatch.js` 轮询（默认 15s，`ARTICLE_VERSION_POLL_MS` 可调；页面隐藏时暂停，回到前台补一次）。编辑抽屉发现版本变化就禁用「存为草稿 / 立即发布」，按 state 区分「在别处被修改」与「刚被站长审核过」，给出「复制正文 / 刷新并关闭」；审核列表把变化的行标成「作者刚改过」（state 仍是待审）或「已被处理」（state 变了，多审核场景）并禁用通过/驳回，预览对话框里也会提示。
- **审核占用**：站长打开预览或点通过/驳回前，先 `POST /article/review-lock/{id}` 占住这一篇（单篇，Redis TTL 10 分钟）；抢不到就提示「当前文章审核工作已有其他审核介入」并中止。预览关闭、审核提交结束、面板卸载时释放；放弃审核靠 TTL 过期。
- **取编辑器实例统一走 `currentQuill()`**：`ready` 之前 `getQuill()` 会抛异常，而打开 / 关闭抽屉都要经过编辑器，抛一次就能把抽屉卡成打不开；`closeDrawer()` 也刻意**先落开关再清表单**
- **编辑器高度**：`.ql-container` 只有 `min-height: 350px`，而 Quill 的 `.ql-editor` 是 `height: 100%`——**父级高度只来自 `min-height`（高度不确定）时，百分比会退化成 `auto`**，编辑器只占内容高，下面那截是容器撑出来的死区：看得见、点上去没有光标（新建文章 / 短稿最明显，内容超过 350px 就正常）。所以下限也放在 `.ql-editor` 自己身上
- **表格（只读块）**：Quill 1.3 没有表格格式，`<table>` 插进编辑器会被摊平成段落，所以导入时把表格**整块当嵌入块**插入（`TableEmbed`，`blotName: tableEmbed`，DOM 为 `<div class="ql-table-embed"><table>…`）：编辑器里能看到、能删、能整体复制，**单元格不能在编辑器里改**（要改就重新导入 Markdown）。回填靠剪贴板 matcher 按类名认回嵌入块（`clipboard.js` 的 `matchBlot` 走 `Parchment.query`，`addMatcher` 支持选择器），否则第二次编辑就会被摊平；展示端样式在 `assets/quill-content.scss`（编辑器里额外给一层虚线轮廓，提示它是整块只读内容）

**公式为什么不认单独的 `$..$`**：KaTeX 的扫描器只按分隔符配对、不看边界，认了 `$` 就会把「价格 $5 到 $10」整段当公式；它又没有反斜杠转义分支（转义 `\$` 只会在页面上露出反斜杠）。所以展示端只认 `$$` / `\[` / `\(`，Markdown 导入时把 `$..$` 规范成 `\(..\)`。

**渲染在哪发生**：客户端、在 `v-html` 之后（`renderMathIn`），所以 KaTeX 生成的标签**不进存储、也不需后端白名单放行**；正文页、预览抽屉、审核面板三处共用。渲染是幂等的，不会因为重复调用把公式渲染坏。

> 已知取舍：公式以 LaTeX 原文存进正文，**文章列表的摘要会把 `$..$` 当普通文字显示出来**。要抹平得在后端生成摘要时剔掉公式段，归入后续待办。

### 页面视图（views/）

> **`v-loading` 的目标必须有定位**：遮罩（`.el-loading-mask`）是绝对定位的，而这份 Element Plus 版本**不会**给加载目标补 `position: relative`（代码里已没有 `el-loading-parent`，只剩 CSS 里那条规则）。目标若是 `static`、祖先也没定位，遮罩就会锚到初始包含块 = **整个视口**（连固定页头一起罩住，看着「太靠上」）。`main.scss` 已给 `.el-main / .el-aside / .el-table` 兜了定位；把 `v-loading` 挂到别的容器上时，记得那个容器也要有定位。
>
> **遮罩的层级压在页面层**：Element Plus 给 `.el-loading-mask` 的默认 `z-index` 是 2000，会盖住右下角固定的 AI 助手（`z-index: 1000`）。`main.scss` 用 `body .el-loading-mask` 把它压到 5（用 `body` 前缀提权重，因为 `main.scss` 先于 Element Plus 的样式加载）。对话框 / 抽屉自带层叠上下文，里面的遮罩不受影响。
>
> **每个遮罩只跟自己的模块**：一页里有多个独立请求时，各用各的 `loading` 标志、各自启动加载器，任何一个慢（或失败）都不该拖住其它模块的遮罩。文章详情的正文 / 作者卡 / 热榜 / 评论、`publicHome` 的站点配置 / 登录态 / 热榜 / 文章 / 站长卡、后台首页的统计与「每日一句」都按这个口径拆开；新页面照此办理，不要把几个请求塞进同一个 `loading`。

| 页面 | 功能 |
|---|---|
| `publicHome.vue` | 文章公开列表（分类筛选 / 搜索 / 热门 Top10 / 站内通知铃铛，未登录不显示）|
| `articleInfo.vue` | 文章详情 + 评论 + 站内通知铃铛。左上角提供「返回文章列表」入口；标题下方元信息栏左侧放置分类标签、作者、发布日期与阅读数，「举报文章」置于元信息栏最右侧，与左侧分类标签远隔两端避免误触。正文里的 LaTeX 公式在渲染后（`renderMathIn`）展示 |
| `login.vue` | 登录 / 注册 / 找回密码（注册与找回密码的图形码走弹窗，登录的图形码内联）。**账号 / 密码口径与后端一致**：用户名 1–15、密码 1–72、都不允许空白（前端在注册 / 改密 / 找回三处校验；**登录输入框不拦空格**，兼容早期注册的历史账号）|
| `readerHome.vue` | 读者中心布局（复用 `UserLayout`，含站内通知）|
| `mainPage.vue` | 后台侧边栏布局（复用 `UserLayout`，含站内通知）|
| `UserInfo.vue` | 用户信息查看与修改。昵称与**个性签名**都走内容规则：格式类就地报错（输入框下）；命中内容规则时接口仍回 `code=0`，按 `data.status=PENDING` 提示「已提交审核」（info 而不是红字）；成功改名后 7 天内不能再改，**昵称与个签共用一个锁定期**。个性签名**只对作者与站长展示**，读者看不到这一项，后端也会丢弃读者提交的签名 |
| `UserLogo.vue` | 头像提交与重置（读者端与后台端共用）。待审期间头像框打上「审核中」角标、上传与重置按钮锁住，并展示待审或上次被拒的理由。**站长自己的头像免审核**，提交即生效，提示文案也按角色区分（提交与重置后都调 store 的 `refreshUserLogo()` 回写，顶栏随之更新）选图后先按 **1:1** 裁剪（`ImageCropper`），提交的是裁剪产物；动图跳过裁剪 |
| `UserResetPassword.vue` | 修改密码 |
| `AvatarReview.vue` | 头像审核（站长）：缩略图点开看原图、通过/拒绝，拒绝弹窗收理由 |
| `ReportManage.vue` | 举报处理（站长）：按状态筛举报，「查看」跳到被举报对象、「删评论 / 下架」调各自既有的接口处置内容，「处置 / 驳回」只改举报记录。**内容处置与举报标记是两步**，页面按钮文案照这个事实写 |
| `ReviewCenter.vue` | **审核中心（站长）**：左侧五类待办列表（带角标 + 合计，计数来自 `GET /review/summary`），右侧对应面板。五种审核原先散在三个页面，这里只做**收拢与呈现**——不新建统一审核表、不改业务逻辑。文章与申请两个面板是本轮新拆的（`components/review/`），**资料审核（`ProfileReviewPanel.vue`：昵称命中内容规则才会进队列，通过写回用户并起 7 天锁定期）也是新拆的**，头像与举报直接复用原有页面组件。**文章驳回必须填理由**（弹窗 textarea，理由会展示给作者，作者改完可重投）；**通过 / 驳回都会带上当前行的 `version`**，作者在审阅期间改过稿时后端会拒绝并提示刷新 |
| `home.vue` | 后台数据统计。**「我的发布」只算本人已发布**（草稿、待审、已驳回都不计；作者卡的「发布文章」同源同口径），来自 `GET /user/userInfo` 的 `articlesTotal`；「全站文章 / 审核通过 / 驳回」来自 `GET /article/count`，是**全站**口径，两组数不能互相印证 |
| `ArticleManage.vue` | 文章撰写、编辑、删除、审核。界面只有「存为草稿 / 立即发布」两个按钮，因此**已发布文章的任何编辑都会走「重新送审」（`1→2`）**，不存在「改了但不送审」的路径。编辑抽屉打开时整行拷贝（含 `version`），保存时随 article JSON 回传——期间文章被别人改过，后端会拒绝并提示刷新。**发布时间排序**：点表头在升 / 降序间切换（`sortable="custom"` + `sort-orders` 只留两态），`timeOrder` 随筛选与翻页保留，只有「重置」（同时 `clearSort()` 清箭头）或刷新页面才清；表格不放在 `v-if="!isLoading"` 里，否则每次请求重建表格会把排序状态一起丢掉。**被驳回稿的驳回理由**在状态列「已驳回」标签上悬停可见，打开编辑抽屉时也会以顶部提示条展示（理由由站长在审核中心填写，作者保存后即清空）。命中违禁词的稿件在状态列显示红色「命中违禁词」标记、预览抽屉顶部列出命中的词（**草稿不扫**：草稿既不判违禁词也不打标，只有送审 / 发布才判定）；**站长保存命中稿件后会弹窗告知已转入待审**（作者侧不提示，避免拿词表试探）。标题规则允许中间空格、禁止首尾空格。**分类下拉旁有「新建」**：写文章时没有合适的分类可就地新建并自动选中，不必先存草稿再跑一趟分类页（重名由后端唯一索引拦下，前端如实显示原因）封面选好后先按 **3:2** 裁剪再本地预览。工具栏在 snow 默认项之外补了**字号 6 档**、**插入公式**（∑，带实时预览）与**导入 Markdown**（M↓）；正文里的公式在预览抽屉里也照常渲染。**列表刷新口径**：只在新增 / 修改 / 删除成功后刷新，且**保留当前分页与筛选**；打开或关闭抽屉不再动列表（清稿走 `resetArticleForm`，**连筛选条件与分页都不碰**）；**只有搜索框的「重置」**才清条件并重回第一页，删掉的正好是当前页最后一条时回退一页。**两个抽屉都带 `append-to-body`**：不 teleport 的话，页面容器的入场动画（`.article-manage-container` 的 `fadeIn` 带 `translateY`、路由过渡带 `translateX`）会在动画那 0.5 秒里成为 `position: fixed` 的参照物——抽屉先贴容器右边缘（右侧留白），动画一结束 transform 撤掉就弹回视口，看起来就是「首次打开时回弹」。抽屉内部的 Element 元素样式因此要挂在抽屉根节点的 class（`.article-drawer`）上，不能再依赖页面容器。**未提交的稿子有本地草稿兜底**：编辑中防抖 2s 把标题/分类/正文写进 localStorage（`utils/articleDraft.js`），刷新或关页后，下次**点「添加文章」**会问「X 分钟前有一份未提交的草稿，恢复？」（恢复 / 丢弃）——**点「修改」不弹**，草稿留着不丢；保存成功或确认关闭抽屉时清除；封面是本地 File 存不下来，恢复时需重选 |
| `ArticleCategory.vue` | 分类增删改查 |
| `AuthorApply.vue` | 申请成为作者（提交申请 + 查看审核状态）|
| `AccountManage.vue` | 账号管理（站长） |

## 页面布局与滚动

页面级滚动容器是 `components/UserLayout.vue` 里的 `.router-content`（`flex: 1; overflow: auto`）。

**页面自身不要再写 `height: 100% + overflow: hidden`** —— `height:100%` 会让页面恰好撑满容器（永不「超出」→ 外层不产生滚动），`overflow:hidden` 又把超出部分裁掉，两者一夹就是「内容超出窗口却滚不动」。需要占满时用 `min-height: 100%`。

`assets/main.scss` 里的 `width: 100% !important` 是**为抵消 Element Plus 给 body 加的滚动条补偿宽度**（`calc(100% - 15px)`）——它与常驻滚动条叠加会多减 15px 造成横向抖动。这条不能删。

## 正文排版类：编辑区与展示侧要各有一份 CSS

Quill 输出的 HTML 用 class 表达排版（`ql-align-center`、`ql-indent-2`…）。snow 主题的 CSS 只在**编辑器**（`ArticleManage.vue`）里引入，而正文页、预览抽屉、审核面板都是 `v-html` 直渲染同一份 HTML——**没有那份 CSS 就没有样式**，现象是「编辑时居中，发出去是左对齐、缩进消失」。

所以展示侧另有一份 `assets/quill-content.scss`（`main.js` 全局引入），覆盖对齐、缩进（正文 `3em/级`，列表项 `1.5em + 3em/级`）、字号档位以及标题、引用块、行内代码、深色代码块与表格的阅读排版样式。

> 列表本身不需要补丁：quill 1.3 输出的是普通 `ul` / `ol` + `li`，符号走浏览器默认（`data-list` 那套是 Quill 2.x 的形态，本版本 CSS 里一次都没出现）。
>
> 新增任何「靠 class 生效」的排版（例如字号档位 `ql-size-*`）时，**编辑、展示两侧都要补 CSS**；只加工具栏不补样式，等于只改了一半。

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

## 部署到 Nginx

前端 `dist/` 由 Nginx 托管静态资源，`/api` 反向代理到后端 `8080` 端口。开发环境无需额外配置代理（`vite.config.js` 已内置 `/api` 代理）。

容器化部署时这份配置由 `nginx.conf` 提供（见 `Dockerfile`）。它只监听容器内的 80、**不处理 TLS**——
公网入口的证书终止与域名分流由宿主机上的另一层 Nginx 负责，完整步骤见根 [README](../README.md)
的「Docker 部署」一节。

> 容器内这层的 SSE 关缓冲（`proxy_buffering off`）**不能省**。它逐跳生效，宿主机那层也要各自配一份，
> 否则 AI 问答的打字机效果会在其中一跳被攒成一批返回。

> **上游用变量式 `proxy_pass` + `resolver 127.0.0.11 valid=10s`**：backend 容器重启会换 IP，静态
> `proxy_pass http://backend:8080/` 只在启动时解析一次，之后一直 502 到 nginx 重启；变量式让每次请求
> 重新解析（`valid=10s` 是 DNS 缓存）。代价是 nginx 不再自动剥掉 `location` 前缀，必须显式
> `rewrite ^/api/(.*)$ /$1 break;`。另外这份配置是 **COPY 进镜像**的——改了要重建 frontend 镜像。
