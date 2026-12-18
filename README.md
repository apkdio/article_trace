# 文迹 · Article Trace

一个由 Spring Boot 后端、Vue 3 前端和 Python RAG 检索问答服务组成的文章发布平台。三者相互隔离，只通过 `article_agent.proto` 这份 gRPC 契约耦合；Java 侧负责 MySQL / Redis / 对象存储，Python 侧不连数据库。

本文档只维护 **项目文件结构、组件说明、接口** 三部分，各子模块不再单独维护 README。

---

## 项目文件结构

```text
article_trace/
├── article_trace_back/                 # Spring Boot 后端（唯一数据所有者）
│   ├── pom.xml
│   ├── src/main/java/com/articleTraceBack/
│   │   ├── Controller/                 # REST 入口（11 个 Controller）
│   │   ├── Service/                    # 业务接口与实现
│   │   │   └── Support/                # 规则/策略/辅助组件
│   │   ├── mapper/                     # MyBatis-Plus Mapper
│   │   ├── pojo/                       # 实体、请求/响应模型、Result、PageBean
│   │   ├── rpc/                        # gRPC 客户端、proto 映射、鉴权拦截器
│   │   ├── config/                     # Redis、异步、通知、敏感词、站点开关、Web 配置
│   │   ├── scheduledTask/              # 定时任务
│   │   ├── annotation/                 # @AllowAnonymous / @RequireRole
│   │   ├── exception/                  # 业务异常与全局异常处理
│   │   ├── constant/                   # 文章状态、内容限制等常量
│   │   ├── Utils/                      # 纯函数与工具
│   │   └── runner/                     # 启动初始化
│   ├── src/main/proto/
│   │   └── article_agent.proto         # 与 agent 共用的 gRPC 契约副本
│   ├── src/main/resources/             # application 配置、敏感词库
│   └── src/test/java/                  # JUnit / SpringBootTest
├── article_trace_front/                # Vue 3 前端
│   ├── src/
│   │   ├── api/                        # 按后端模块拆分的请求封装
│   │   ├── assets/                     # 全局样式与静态图片
│   │   │   ├── main.scss               # 主题令牌与全局基础样式
│   │   │   └── article-content.scss    # 正文排版（编辑器与展示端共用）
│   │   ├── components/                 # 公共组件与业务子组件
│   │   │   ├── article/                # 目录、评论、预览抽屉、公式弹窗
│   │   │   ├── editor/                 # TipTap 编辑器与旧 HTML 适配
│   │   │   └── review/                 # 审核中心子面板与分页条
│   │   ├── constants/                  # 角色、文章状态、申请状态、长度/大小上限
│   │   ├── router/                     # 路由、meta.title、roles 权限、登录守卫
│   │   ├── stores/                     # Pinia 状态与缓存
│   │   ├── utils/                      # 请求层、会话、错误处理、上传裁剪、竞态工具
│   │   └── views/
│   │       ├── public/                 # 公共页、登录、详情、收藏、作者申请、读者壳
│   │       ├── article/                # 文章管理、分类管理
│   │       └── user/                   # 后台首页、审核中心、账号/举报/资料/头像管理
│   ├── package.json
│   └── vite.config.js                  # 开发环境 /api 代理到后端 8080
├── article_trace_agent/                # Python gRPC RAG 检索问答服务
│   ├── proto/article_agent.proto       # 契约副本
│   ├── generated/                      # protoc 生成的 Python stub
│   ├── server/                         # gRPC server 入口与 service 实现
│   ├── tools/                          # 向量/稀疏召回、RRF、LLM、会话、HTML 处理
│   ├── config/                         # agent.yaml、rag.yaml、chroma.yaml、prompts.yaml
│   ├── prompts/                        # 提示词文本
│   ├── tests/                          # agent 测试
│   └── requirements.txt
├── docker/                             # 容器化配置
├── scripts/init_test_db.py             # 重建本地测试库
├── docker-compose.yml                  # 编排 mysql / redis / rustfs / agent / backend / frontend
├── article_trace.sql                   # 表结构唯一维护点
├── .env.example                        # 环境变量样例
└── README.md
```

---

## 组件说明

### 后端

后端是唯一接触 MySQL、Redis、RustFS 的模块，采用 `Controller → Service（接口 + 实现）→ Mapper` 三层。

| 组件/包 | 职责与关键内容 |
|---|---|
| `Controller` | REST 入口与参数绑定，不拼业务 DTO：`ArticleController`、`UserController`、`CategoryController`、`NotificationController`、`AuthorApplyController`、`AvatarApplyController`、`ProfileApplyController`、`ReportController`、`ReviewController`、`AgentController`、`SiteController` |
| `Service` | 业务规则与事务边界；接口 + 实现分文件，跨模块调用走接口 |
| `Service/Support` | 被 Service 复用但不是一次业务动作的规则/策略：`ArticlePublishPolicy`（目标状态计算）、`ArticleSensitivityGuard`（违禁词判定）、`ArticleReviewLock`（审核占用）、`ProfileGuard`（昵称/个签规则）、`AgentRecall`（公开搜索召回降级）、`ReviewSummary`（审核待办汇总）、`SessionExpiryNotifier`（登录到期提醒）、`ObjectReconcileService`（对象对账） |
| `mapper` | MyBatis-Plus Mapper 与自定义 SQL（文章、分类、评论、互动、通知、申请、举报、用户等） |
| `pojo` | 数据库实体与响应模型：`Article`、`WriterInfo`、`User`、`Comment`、`Category`、`Notification`、各类申请与举报记录、`Result`、`PageBean` 等 |
| `rpc` | 与 agent 通信：`ArticleAgentClient`、`ArticleProtoMapper`、`AgentAuthInterceptor`；只在后端调用 gRPC |
| `config` | `RedisConfig`、`AsyncConfig`、`WebConfig`、`NotificationProperties`、`SensitiveWordHolder`、`SiteFeatureProperties` |
| `scheduledTask` | `AgentSyncTask`（文章同步到 agent）、`MailRetryTask`（邮件重试）、`NotificationCleanupTask`（站内信清理）、`ObjectReconcileTask`（对象对账）、`ReviewRemindTask`（待审提醒）、`SyncRedisToDbTask`（浏览量落库）、`SyncSensitiveWordLoader`（敏感词热更新） |
| `Utils` | 鉴权与请求上下文：`TokenCheck`、`CurrentUser`、`CookieUtil`、`JwtUtil`；内容处理：`RichTextCleaner`、`TextExtractor`、`TextNormalizer`、`AhoCorasickUtil`；存储/图片：`RustFsUtil`、`ThumbnailUtil`、`ArticleContentKeys`、`FileCheckUtil`；其他：`BodyImageLimits`、`PageUtil`、`EmailUtil`、`EmailTemplateUtil`、`IPUtil`、`BcryptUtils`、`GlobalExceptionHandler` 等 |
| `annotation` / `exception` / `constant` / `runner` | `@AllowAnonymous`、`@RequireRole`；业务异常与全局异常处理；文章状态/内容限制/通知场景常量；启动初始化 |

关键约束：文章并发保存与审核使用 `version` 条件更新（CAS）；文章状态机由服务端计算；草稿不进敏感词监测；正文 HTML 存对象存储、库里只存对象名；登录态只认 HttpOnly Cookie + Redis 双校验。

### 前端

#### 页面

| 文件 | 路由/用途 | 职责 |
|---|---|---|
| `views/public/publicHome.vue` | `/publicHome` | 公开文章列表、分类筛选、搜索、热门榜、站长卡、通知铃铛 |
| `views/public/articleInfo.vue` | `/article/:id` | 文章详情、作者卡、互动按钮、目录、评论 |
| `views/public/login.vue` | `/login` | 登录 / 注册 / 找回密码、图形验证码、邮箱验证码 |
| `views/public/MyFavorites.vue` | `/reader/favorites`、`/user/favorites` | 我的收藏分页、标题/作者搜索、就地取消收藏 |
| `views/public/AuthorApply.vue` | `/reader/apply` | 作者申请表单与审核结果 |
| `views/public/readerHome.vue` | `/reader/**` | 读者中心布局 |
| `views/article/ArticleManage.vue` | `/article/list` | 文章列表、筛选、编辑抽屉、封面裁剪、版本探针、预览/历史抽屉 |
| `views/article/ArticleCategory.vue` | `/article/category` | 分类列表与增删改 |
| `views/user/mainPage.vue` | `/mainPage` | 作者/站长后台布局、侧边菜单、审核待办角标 |
| `views/user/home.vue` | `/home` | 后台首页：欢迎语、每日一句、文章统计卡 |
| `views/user/ReviewCenter.vue` | `/review/center` | 审核中心：五类待办汇总与面板切换 |
| `views/user/AccountManage.vue` | `/user/accountManage` | 站长账号管理：角色变更、删除账号 |
| `views/user/AvatarReview.vue` | `/avatar/review` | 头像审核面板（审核中心复用） |
| `views/user/ReportManage.vue` | `/report/manage` | 举报处理面板（审核中心复用） |
| `views/user/UserInfo.vue` | `/user/info`、`/reader/info` | 基本资料：昵称、个签、邮箱、待审状态 |
| `views/user/UserLogo.vue` | `/user/updateLogo`、`/reader/updateLogo` | 头像上传、裁剪、待审状态、重置头像 |
| `views/user/UserResetPassword.vue` | `/user/updatePassword`、`/reader/updatePassword` | 修改密码 |
| `views/error.vue` | `/error`、兜底路由 | 错误页 |

#### 组件

| 分组 | 组件 | 职责 |
|---|---|---|
| 公共页壳 | `PublicLayout`、`PublicHeader`、`UserMenu` | 公共页布局、页头搜索/主题/通知/用户菜单、页脚 |
| 后台页壳 | `UserLayout`、`SideMenuGroup`、`PageHeader`、`InfoFormShell`、`SessionExpiryChip` | 后台布局、侧边菜单分组、页面标题、表单壳、登录到期提示 |
| 通用交互 | `SearchTypeInput`、`UserTypeTag`、`UserCell`、`AppPagination`、`ReportButton` | 标题/作者搜索切换、角色标签、用户单元格、分页代理、举报入口 |
| 文章展示 | `AuthorCard`、`TopArticlesList`、`ArticleInteractButtons`、`LikeIcon` | 作者卡、热门文章榜、点赞/收藏按钮与图标 |
| 文章子组件 | `ArticleToc`、`ArticleCommentSection`、`ArticlePreviewDrawer`、`FormulaDialog` | 目录、评论区、预览/历史抽屉、公式输入与预览 |
| 审核组件 | `review/ArticleReviewPanel`、`review/AuthorApplyPanel`、`review/ProfileReviewPanel`、`review/ReviewPager` | 文章/作者申请/资料审核面板、统一审核分页条 |
| 编辑器/上传 | `editor/TipTapEditor`、`ImageCropper`、`editor/legacyHtml` | TipTap 富文本编辑、固定比例/自由裁剪、旧 HTML 兼容 |
| 全局能力 | `NotificationBell`、`AgentChat`、`StatCard` | 站内通知抽屉与轮询、AI 问答浮层、统计卡 |

#### Store

| Store | 职责 |
|---|---|
| `userInfo` | 登录态、当前用户资料、角色、统计数、会话引导与刷新；持久化到 localStorage |
| `session` | 会话剩余时长与过期状态 |
| `theme` | 明暗主题，持久化到 localStorage |
| `category` | 分类列表 60s TTL 缓存 + 并发单飞；分类写操作后 force 刷新 |
| `publicData` | 热榜、站长信息 60s TTL 缓存 + 并发单飞 |
| `reviewSummary` | 审核中心五类待办数；登出/换号和登录时清理 |
| `searchConditions` | 门户搜索条件暂存 |

#### 路由与工具约定

- 路由表在 `router/index.js`：登录守卫统一走 `userInfoStore().bootstrapSession()`；页面权限由 `meta.roles` 控制，读者路由 `/reader/**`，作者/站长后台 `/mainPage` 下的 `/home`、`/article/**`、`/user/**`、审核路由按角色开放。
- 页面标题走路由 `meta.title`。
- 请求层在 `utils/request.js`：统一 `baseURL=/api`、`withCredentials`、15 秒超时；上传接口单独 60 秒；401/403/413 统一处理并标记 `handled`，调用方用 `utils/requestError.js` 避免重复提示。
- 会话与鉴权：`utils/session.js`、`utils/auth.js`、`utils/loginCheck.js`；不读取也不保存 JWT。
- 竞态与列表：`utils/useRequestSeq.js`（`useRequestSeq` / `usePagedList`）、`utils/useReviewList.js`、`utils/useReviewActions.js`、`utils/visibilityWatch.js`、`utils/versionWatch.js`。
- 图片与草稿：`utils/upload.js`、`utils/bodyImages.js`、`utils/articleDraft.js`、`components/ImageCropper.vue`。
- 样式：主题令牌在 `assets/main.scss`；正文排版在 `assets/article-content.scss`，编辑器与展示端共用；抽屉/对话框统一 `append-to-body`。

### Agent

| 组件 | 职责 |
|---|---|
| `server/server.py` | gRPC 服务启动入口，监听 50051 |
| `server/service_impl.py` | `ArticleAgentService` 实现：入库、同步、删除、搜索、问答、会话、健康检查 |
| `tools/vector_store.py` | 向量库（Chroma）读写 |
| `tools/sparse_retriever.py` / `tools/hybrid_retriever.py` | BM25 稀疏召回与混合召回 |
| `tools/rrf_fusion.py` | 多路召回 RRF 融合 |
| `tools/llm_tool.py` / `tools/prompts_tool.py` | LLM 调用与提示词组装 |
| `tools/article_agent.py` / `tools/context_store.py` | 问答编排、会话上下文存储 |
| `tools/html_util.py` / `tools/config_tool.py` / `tools/path_tool.py` / `tools/log_tool.py` | HTML 清洗、配置、路径、日志 |
| `proto/article_agent.proto` + `generated/` | gRPC 契约与生成的 stub；与后端副本保持一致 |

Agent 不连 MySQL，文章内容由后端读取对象存储后通过 gRPC 推送；生成模型不可用时只保留召回能力，不影响站内搜索。

---

## 接口

### 通用约定

- REST 统一响应：`{ "code": 0, "message": "...", "data": ... }`，`code=0` 成功，非 0 失败。
- 登录态通过 HttpOnly Cookie `article_trace_token` + Redis 双校验；前端不持有令牌。
- 公开接口标 `@AllowAnonymous`；站长接口按 `/xxx/manage/**` 命名，并要求 `@RequireRole` 与 Service 侧校验双重保护。
- 公开接口不返回 `username` 登录名；文章详情的作者信息通过内联 `writerInfo` 返回，不再单独提供作者信息接口。
- 文件上传使用 `multipart/form-data`；文章新增/更新可同时携带封面文件。

### REST API

#### 用户 `/user`

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/user/captcha` | 获取图形验证码（发送邮箱验证码前使用） |
| POST | `/user/email/code` | 发送邮箱验证码（`scene=register\|reset`） |
| POST | `/user/register` | 注册（校验邮箱验证码 + 邮箱唯一） |
| POST | `/user/login` | 登录（失败限流；需时携带图形验证码） |
| GET | `/user/loginCheck` | 登录态校验 |
| POST | `/user/logout` | 登出 |
| POST | `/user/forgetPass` | 忘记密码 |
| GET | `/user/userInfo` | 当前用户信息 |
| PATCH | `/user/update` | 修改昵称 / 个签 / 邮箱（内容规则命中进待审） |
| PATCH | `/user/updatePass` | 修改密码 |
| GET | `/user/masterInfo` | 站长公开资料（`WriterInfo`） |
| GET | `/user/favorites` | 我的收藏分页（可按标题/作者搜索） |
| GET | `/user/nowLogo` | 当前生效头像三字段 |
| PATCH | `/user/updateUserLogo` | 提交待审头像（`multipart`） |
| DELETE | `/user/removeUserLogo` | 重置当前头像（有待审头像时拒绝） |
| GET | `/user/accountManage` | 账号分页（站长） |
| PATCH | `/user/changeType` | 变更角色（站长） |
| DELETE | `/user/delete` | 删除账号（站长） |

#### 文章 `/article`

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/article/list` | 我的文章分页（可按分类、状态、关键词、发布时间排序） |
| POST | `/article/add` | 新增文章（`multipart`：`article` JSON + 可选 `cover`） |
| PATCH | `/article/update/{id}` | 更新文章（`multipart`，同样可带 `cover`） |
| DELETE | `/article/delete` | 删除文章 |
| GET | `/article/count` | 文章统计 |
| GET | `/article/manageArticles` | 全站文章分页（站长） |
| PATCH | `/article/assess` | 审核文章（站长）：通过 / 驳回，驳回需理由 |
| GET | `/article/version/{id}` | 单篇版本探针（作者本人或站长） |
| POST | `/article/versions` | 批量版本探针（站长） |
| POST | `/article/review-lock/{id}` | 占用审核锁 |
| DELETE | `/article/review-lock/{id}` | 释放审核锁 |
| GET | `/article/history/{id}` | 时光机：本人已发布版本列表 |
| GET | `/article/history/{id}/{version}` | 时光机：读取某版正文 |
| GET | `/article/public/list` | 公开文章分页/搜索；关键词可走 agent 混合召回并自动降级 |
| GET | `/article/public/{id}` | 公开文章详情；内联 `writerInfo`，剥离内部创建人字段，附带点赞/收藏统计 |
| GET | `/article/public/hot` | 热门文章 Top10 |
| PATCH | `/article/public/{articleId}/views` | 上报浏览量 |
| GET | `/article/{articleId}/comments` | 评论分页 |
| POST | `/article/{articleId}/comments` | 发表评论（需登录） |
| DELETE | `/article/comments/{commentId}` | 删除评论（站长/文章作者/评论本人） |
| PUT | `/article/{articleId}/like` | 点赞（幂等，需登录） |
| DELETE | `/article/{articleId}/like` | 取消点赞（幂等，需登录） |
| PUT | `/article/{articleId}/favorite` | 收藏（幂等，需登录） |
| DELETE | `/article/{articleId}/favorite` | 取消收藏（幂等，需登录） |

#### 分类 `/category`

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/category/add` | 新增分类 |
| GET | `/category` | 分类列表 |
| PATCH | `/category/update/{id}` | 更新分类 |
| DELETE | `/category/delete/{id}` | 删除分类 |

#### 作者申请 `/applyAuthor`

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/applyAuthor` | 提交作者申请（理由可选） |
| GET | `/applyAuthor/mine` | 我的最新申请状态 |
| GET | `/applyAuthor/manage/list` | 申请列表（站长） |
| PATCH | `/applyAuthor/manage/review/{id}` | 审批（站长） |

#### 头像审核 `/avatar`

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/avatar/mine` | 我的最新头像提交记录 |
| GET | `/avatar/manage/list` | 头像审核列表（站长） |
| PATCH | `/avatar/manage/review/{id}` | 头像审批（站长） |

> 头像提交入口是 `PATCH /user/updateUserLogo`，这里只负责查询与审核。

#### 资料审核 `/profile`

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/profile/manage/list` | 昵称 / 个签审核列表（站长） |
| PATCH | `/profile/manage/review/{id}` | 资料审核（站长） |

#### 举报 `/report`

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/report` | 举报文章 / 评论 / 用户（需登录） |
| GET | `/report/manage/list` | 举报列表（站长，可按状态筛选） |
| PATCH | `/report/manage/handle/{id}` | 处置或驳回举报（站长）；内容处置复用评论删除/文章审核接口 |

#### 审核中心 `/review`

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/review/summary` | 五类待办数汇总（文章/头像/作者申请/资料/举报，站长） |

#### 站内通知 `/notification`

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/notification/list` | 我的站内信分页（可按类型筛选） |
| GET | `/notification/unreadCount` | 未读数 + 会话剩余时长 `{count, expiresIn}` |
| PATCH | `/notification/read/{id}` | 标记单条已读 |
| PATCH | `/notification/readAll` | 全部已读 |
| DELETE | `/notification/{id}` | 删除单条通知（仅本人） |

#### 检索问答 `/agent`

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/agent/ask` | 检索 + LLM 问答（SSE 流式，含 `session` / `articles` / `delta` / `done` / `error` 事件） |
| GET | `/agent/sessions` | 当前用户会话列表 |
| GET | `/agent/sessions/{sessionId}/messages` | 会话历史消息 |
| DELETE | `/agent/sessions/{sessionId}` | 删除会话 |
| GET | `/agent/health` | Java 开关 `enabled` + agent 可用性 `ok` 与入库统计 |

#### 站点开关 `/site`

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/site/features` | 公开站点功能开关（注册、评论、作者申请、Logo、站名） |

> 站内搜索没有独立接口，复用 `GET /article/public/list`；agent 关闭或超时时自动降级为标题匹配。

### gRPC 契约

契约文件两份，必须保持一致：

- `article_trace_back/src/main/proto/article_agent.proto`
- `article_trace_agent/proto/article_agent.proto`

服务名：`ArticleAgentService`

| RPC | 流式 | 用途 |
|---|---|---|
| `IngestArticle` | 一元 | 单篇文章入库/更新 |
| `BatchIngestArticles` | 一元 | 批量入库 |
| `DeleteArticles` | 一元 | 删除文章索引 |
| `SyncArticles` | 客户端流 | 全量/增量同步文章到 agent |
| `Ask` | 服务端流 | 多轮问答（流式返回答案增量、命中文章、会话 ID） |
| `Search` | 一元 | 混合召回检索（不生成） |
| `ListSessions` | 一元 | 会话列表 |
| `GetSessionMessages` | 一元 | 会话历史消息 |
| `DeleteSession` | 一元 | 删除会话 |
| `ListIds` | 一元 | 列出已入库文章 ID（对账） |
| `Health` | 一元 | 健康状态与模型、入库统计 |

### 前端接口对接约定

- 所有 axios 请求统一走 `src/utils/request.js`：`baseURL=/api`、`withCredentials`、超时 15 秒；文章保存、封面/头像上传单独 60 秒。
- 统一响应 `{code, message, data}`；业务失败由调用方判断 `code !== 0`，网络/HTTP 异常按 `handled` 标记避免重复提示。
- 401 清理用户会话并跳登录（公开页只提示不跳转）；403 提示无权限；413 提示内容过大。
- 原生 `fetch` 接口独立处理登录态：`/api/agent/ask`（SSE）、`/api/agent/health`、`/api/site/features`，避免触发全局 401 跳转。
- API 模块对应关系：

| 前端文件 | 覆盖范围 |
|---|---|
| `api/user.js` | 登录/注册/找回密码、用户资料、头像、账号管理、登出 |
| `api/article.js` | 文章列表/详情/增删改、审核、版本、历史、评论、热门、站长信息 |
| `api/category.js` | 分类增删改查 |
| `api/interaction.js` | 点赞/取消、收藏/取消、我的收藏 |
| `api/notification.js` | 通知列表、未读数、已读、删除 |
| `api/apply.js` | 作者申请提交/查询/审核 |
| `api/avatar.js` | 头像审核记录/列表/审批 |
| `api/profile.js` | 资料审核列表/审批 |
| `api/report.js` | 举报提交/列表/处置 |
| `api/review.js` | 审核待办汇总 |
| `api/site.js` | 站点功能开关 |
| `api/agent.js` | 健康检查、SSE 问答、会话列表/历史/删除 |
