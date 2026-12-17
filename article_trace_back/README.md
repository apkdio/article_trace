# 文迹 · 后端（article_trace_back）

基于 **Spring Boot 3 + MyBatis-Plus** 的文章平台后端服务，采用 `Controller → Service → Mapper` 三层架构，为前端提供 REST 接口，并通过 gRPC 与 `article_trace_agent` 检索问答服务通信。

## 技术栈

| 类别 | 技术 | 版本 |
|---|---|---|
| 框架 | Spring Boot | 3.5.9 |
| 语言 | Java | 21 |
| ORM | MyBatis-Plus | 3.5.15 |
| 数据库 | MySQL | 8.0 |
| 缓存 | Redis（Lettuce） | — |
| 对象存储 | RustFS（AWS S3 SDK） | 2.25.27 |
| 鉴权 | JWT（java-jwt） | 4.4.0 |
| 密码加密 | BCrypt（jbcrypt） | 0.4 |
| HTML 解析 | jsoup | 1.17.2 |
| RPC | gRPC / Protobuf | 1.68.1 / 3.25.5 |
| 邮件 | Spring Mail（SMTP） | — |
| 其他 | Lombok / Validation / Actuator | — |

## 目录结构

```
article_trace_back/
├── pom.xml                                  # Maven 依赖管理（含 gRPC + protobuf 插件）
├── res/
│   └── sensitive_words_templete.txt         # 外部词库模板（部署时 mv 成 sensitive_words.txt，运行期热更新）
└── src/main/
    ├── proto/
    │   └── article_agent.proto              # gRPC 契约（与 agent 侧共享，mvn compile 自动生成 stub）
    ├── java/com/articleTraceBack/
    │   ├── ArticleTraceBackApplication.java # 启动类（@EnableScheduling）
    │   ├── Controller/                      # 控制层（REST 接口）
    │   │   ├── ArticleController.java       #   文章：增删改查/审核/封面/公开阅读/评论/点赞收藏
    │   │   ├── CategoryController.java      #   分类：增删改查
    │   │   ├── UserController.java          #   用户：注册/登录/信息/账号管理/作者与站长信息
    │   │   ├── AgentController.java         #   检索问答/会话管理/探活
    │   │   ├── NotificationController.java  #   站内信（列表/未读数/已读/删除）
    │   │   ├── AuthorApplyController.java   #   作者申请（提交/列表/审批）
    │   │   ├── AvatarApplyController.java   #   头像审核（待审状态/审核列表/审批）
    │   │   └── ReportController.java        #   举报（提交/站长列表/处置）
    │   ├── Service/                         # 业务层（接口 + 实现）
    │   │   ├── ArticleService.java / ArticleServiceImpl.java
    │   │   ├── CategoryService.java / CategoryServiceImpl.java
    │   │   ├── UserService.java / UserServiceImpl.java
    │   │   ├── AgentSessionService.java / AgentSessionServiceImpl.java
    │   │   ├── NotificationService.java / NotificationServiceImpl.java
    │   │   ├── MailService.java / MailServiceImpl.java
    │   │   ├── EmailCodeService.java / EmailCodeServiceImpl.java      # 邮箱验证码（注册/找回密码）
    │   │   ├── CaptchaService.java / CaptchaServiceImpl.java          # 图形验证码（人机校验）
    │   │   ├── LoginAttemptService.java / LoginAttemptServiceImpl.java # 登录失败计数与黑名单
    │   │   ├── AuthorApplyService.java / AuthorApplyServiceImpl.java
    │   │   ├── AvatarApplyService.java / AvatarApplyServiceImpl.java   # 头像上传审核
    │   │   ├── ProfileApplyService.java / ProfileApplyServiceImpl.java # 资料审核（昵称 / 个签）
    │   │   ├── ReportService.java / ReportServiceImpl.java             # 举报（提交/查询/处置）
    │   │   └── Support/                     # 层内支撑：规则 / 策略类，不是「接口 + 实现」那种 Service
    │   │       ├── ProfileGuard.java        #   昵称 / 个签内容规则（格式类直接拒、内容类落待审）
    │   │       ├── ArticleSensitivityGuard.java # 违禁词判定：草稿不扫、命中转待审、按结果打标
    │   │       ├── ArticlePublishPolicy.java #  发布意图 + 角色 → 目标状态（作者只能送审）
    │   │       └── SessionExpiryNotifier.java #  登录到期提醒（6h / 1h 两档，按 token 去重）
    │   ├── rpc/                             # gRPC 客户端（调用 agent）
    │   │   ├── ArticleAgentClient.java      #   8 个 RPC 方法封装（另含 isEnabled/init/shutdown；容错 + 超时 + 共享密钥）
    │   │   ├── AgentAuthInterceptor.java    #   给每个 RPC 附 x-agent-key 共享密钥（两侧同配才校验）
    │   │   └── ArticleProtoMapper.java      #   Java 实体 ↔ proto 消息转换
    │   ├── mapper/                          # 数据访问层（MyBatis-Plus）
    │   │   ├── ArticleMapper.java           #   文章自定义 SQL（分页/统计/批量加浏览量）
    │   │   ├── CategoryMapper.java
    │   │   ├── CommentMapper.java
    │   │   ├── NotificationMapper.java      #   站内信（含分页/统计）
    │   │   ├── NotificationMailMapper.java  #   邮件投递记录
    │   │   ├── ArticleInteractionMapper.java #  点赞 / 收藏（写入、计数、详情聚合、我的收藏分页）
    │   │   ├── AuthorApplyMapper.java       #   作者申请（含联查/统计）
    │   │   ├── AvatarApplyMapper.java       #   头像审核（含联查/统计）
    │   │   ├── ReportMapper.java            #   举报（含联查/统计）
    │   │   └── UserMapper.java
    │   ├── pojo/                            # 实体与数据对象
    │   │   ├── Article.java                 #   文章实体
    │   │   ├── ArticleSnapshot.java         #   文章写路径的入口快照（状态 / 旧对象名 / 版本号）
    │   │   ├── ArticleInteractionStats.java #  详情页互动聚合（计数 + 本人是否已操作）
    │   │   ├── Category.java                #   分类实体
    │   │   ├── Comment.java                 #   评论实体
    │   │   ├── User.java                    #   用户实体
    │   │   ├── Result.java                  #   统一响应包装
    │   │   ├── PageBean.java                #   分页包装
    │   │   ├── WriterInfo.java              #   作者信息视图对象
    │   │   ├── AgentAskRequest.java         #   问答请求体
    │   │   ├── AgentMatchedArticle.java     #   问答命中的文章
    │   │   ├── AgentSession.java            #   会话摘要（列表项）
    │   │   ├── AgentChatMessage.java        #   会话消息
    │   │   ├── Notification.java            #   站内信
    │   │   ├── NotificationMail.java        #   邮件投递记录
    │   │   ├── AuthorApply.java             #   作者申请
    │   │   ├── AvatarApply.java             #   头像审核记录
    │   │   ├── Report.java                  #   举报记录
    │   │   └── RegisterUserPojo.java / ForgetPassPojo.java / UpdatePassPojo.java
    │   ├── annotation/                      # 接口权限注解（方法级）
    │   │   ├── AllowAnonymous.java          #   公开接口（可匿名；有效令牌仍还原身份）
    │   │   └── RequireRole.java             #   登录且角色在允许列表内
    │   ├── Utils/                           # 工具类
    │   │   ├── AhoCorasickUtil.java         #   Aho-Corasick 敏感词匹配
    │   │   ├── BcryptUtils.java             #   BCrypt 密码加密
    │   │   ├── JwtUtil.java                 #   JWT 生成与解析
    │   │   ├── TokenCheck.java              #   登录拦截器（三层认证 + 注解权限判定）
    │   │   ├── ThreadLocalUtil.java         #   ThreadLocal 上下文传递
    │   │   ├── RichTextCleaner.java         #   富文本清洗（jsoup）
    │   │   ├── TextExtractor.java           #   纯文本提取/摘要（剔除公式段）
    │   │   ├── RustFsUtil.java              #   RustFS/S3 对象存储封装
    │   │   ├── ThumbnailUtil.java           #   图片缩略图生成（Thumbnailator）
    │   │   ├── EmailUtil.java               #   邮件发送（SMTP，含 multipart 双载体）
    │   │   ├── EmailTemplateUtil.java       #   邮件模板加载与占位符渲染
    │   │   ├── FileCheckUtil.java           #   上传图片校验（MIME 与扩展名都须通过）
    │   │   ├── PageUtil.java                #   分页参数归一化 + 偏移量/总页数
    │   │   ├── IPUtil.java                  #   客户端 IP 获取
    │   │   └── GlobalExceptionHandler.java  #   全局异常捕获
    │   ├── config/                          # 配置类
    │   │   ├── WebConfig.java               #   拦截器注册
    │   │   ├── RedisConfig.java             #   Redis 双库模板配置
    │   │   ├── SensitiveWordHolder.java     #   敏感词匹配器持有者（业务与定时任务共用可替换引用）
    │   │   ├── NotificationProperties.java  #   通知/邮件配置绑定
    │   │   └── AsyncConfig.java             #   邮件异步线程池
    │   ├── constant/                        # 常量 / 单一来源定义
    │   │   ├── ArticleState.java            #   文章状态（0 草稿 / 1 已发布 / 2 待审 / 3 驳回）
    │   │   ├── ApplyStatus.java             #   申请 / 举报记录状态（待处理 / 通过或已处置 / 驳回）
    │   │   ├── ContentLimits.java           #   长度与上传大小上限（标题 / 昵称 / 签名 / 评论 / 封面 / 头像等）
    │   │   ├── NotifyScene.java             #   通知场景（场景键 / 站内信类型 / 默认渠道 / 邮件模板）
    │   │   ├── ReasonLimits.java            #   审核 / 举报理由长度上限（200）
    │   │   └── RedisKeys.java               #   全部 Redis key 前缀 / 派生规则与配置默认值
    │   ├── runner/
    │   │   ├── AdminInitializer.java        #   启动时自动创建站长账号
    │   │   └── ThumbnailBackfillRunner.java #   存量缩略图补齐（可选）
    │   └── scheduledTask/                   # 定时任务
    │       ├── SyncRedisToDbTask.java       #   Redis 浏览量 → MySQL 同步
    │       ├── SyncSensitiveWordLoader.java #   敏感词库热更新
    │       ├── AgentSyncTask.java           #   知识库增量同步 + 全量对账（gRPC）
    │       ├── MailRetryTask.java           #   失败邮件重试
    │       ├── ReviewRemindTask.java        #   五类待审提醒（文章/头像/作者申请/资料/举报，每 12 小时邮件站长）
    │       └── NotificationCleanupTask.java #   站内信清理（30 天）
    └── resources/
        ├── application.yml                  # 实际配置（含密钥，已 gitignore）
        ├── application_templete.yml         # 配置模板（${} 占位符）
        ├── sensitive_words.txt              # 内置敏感词库
        └── templates/email/                 # 邮件模板（email-code、avatar-rejected、profile-rejected，各含 .html + .txt 两份）
```


## 项目细节实现

### 1. 鉴权与权限控制

**流程**：登录成功 → 后端签发 JWT、→ 存入 Redis → 以 **HttpOnly Cookie**（`article_trace_token`）下发。后续请求由浏览器自动携带该 Cookie，`TokenCheck` 拦截器从 Cookie 读取并校验。
- **JWT 有效期**：勾选「记住我」为 72 小时（`longTime`），否则 24 小时（`shortTime`）。
- **Cookie 安全开关**：`JWT.cookieSecure`（容器侧由 `JWT_COOKIE_SECURE` 透传）。
- **三层校验**：每个请求 `TokenCheck` 都先尝试认证——解析 JWT → 与 Redis 中存储的 Token 比对（单点登录）→ 按登录名回库轻量核对 `id` 与 `type`（只取这两列，对不上说明删号 / 直接改过角色）；全部通过才把身份写进 `ThreadLocalUtil`。公开接口上令牌失效只按匿名处理，不拦阅读，也不会把旧身份当有效身份。库身份核对结果在内存缓存 60 秒（改角色 / 删号本来就会清 Redis 令牌，旧会话仍先被 Redis 挡住）；数据库瞬时不可用时降级信任已验签且 Redis 匹配的令牌身份并记警告日志，避免误判过期或公开页静默匿名。
- **会话键**：`login:token:<用户名>`（`constant/RedisKeys.loginToken`），删除该键即把用户踢下线；2026-12 之前存的是裸用户名，升级后旧会话全部失效、需要重新登录一次。
- **校验失败分三种**：无令牌 / 解析失败 → `NotLoggedInException`（401 + `expired:false`）；JWT 到期，或 Redis 里的令牌被清掉/顶掉、库身份核对不一致 → `SessionExpiredException`（401 + `expired:true`）；身份有效但角色不允许 → `ForbiddenException`（403）。前端只对 401 清会话登出，403 只提示。
- **ThreadLocal**：认证通过后用户信息写入 `ThreadLocalUtil`，业务层无侵入读取；请求结束在 `afterCompletion` 中清理。
- **接口权限（方法注解）**：`TokenCheck` 只负责认证，不再按 URL 前缀配规则（`spring.tokenCheck` 配置段已删除，`WebConfig` 只排除 `/error`）；权限声明写在 Controller 方法上：

| 声明 | 含义 |
| --- | --- |
| 无注解（默认） | 需要登录，不限角色 |
| `@AllowAnonymous` | 公开接口，可匿名访问；带有效 Cookie 仍会还原身份（详情页 `liked/favorited`） |
| `@RequireRole({...})` | 需要登录且角色在允许列表内（`CurrentUser.ROLE_MASTER/AUTHOR/READER`），不符返回 403 |

  - 站长专属（`@RequireRole(CurrentUser.ROLE_MASTER)`）：账号管理 / 改角色 / 删号、`/article/count` 与审核接口（`/article/manageArticles`、`/assess`、`/versions`、`/review-lock/**`）、`/applyAuthor|avatar|profile|report/manage/**`、`/review/summary`；Controller 内仍保留 `CurrentUser.requireMaster()` 兜底。
  - 作者 + 站长（`@RequireRole({ROLE_MASTER, ROLE_AUTHOR})`）：文章写作 / 管理 / 历史接口与分类管理；具体某篇文章是否本人的判断仍在 Controller / Service 内。
  - 公开（`@AllowAnonymous`）：登录 / 注册 / 验证码 / 忘记密码、公开文章阅读与评论列表、作者 / 站长信息、`/site/features`、`/agent/health`。
  - 其余登录动作（点赞 / 收藏 / 评论 / 我的收藏 / 站内信 / 申请 / 举报 / 问答会话等）无需注解，默认要求登录。

### 2. 用户模块（UserController / UserServiceImpl）

- **注册**：读者注册，邮箱验证码校验，密码采用 BCrypt 加密。注册一律为读者，成为作者走「申请-审批」。注册时后端会自动生成一个默认昵称。
- **邮箱口径**：落库、查重、按邮箱取用户、验证码的 Redis 键统一走 `Utils/EmailNormalizer`（trim + 小写）预处理。
- **登录**：校验密码 → 签发 Token → 写 Redis → 下发 HttpOnly Cookie → 记录最后登录时间。
- **账号 / 密码口径**：用户名 、密码 ——**都不允许空白**，用户名上限 15，密码上限72。
- **登出**：`POST /user/logout`，删掉 Redis 中的 Token **并**下发过期 Cookie 让浏览器丢弃它——只删 Redis 的话 Cookie 还在，浏览器下次仍会带着它发请求。
- **忘记密码**：凭注册邮箱 + 邮箱验证码设置新密码；改密后旧登录态立即失效。
- **修改信息/头像**：头像经 `MultipartFile` 上传至 RustFS 的 **avatar 桶**并生成一条待审记录，**此时 `user_pic`字段不改变**（用户仍看到旧头像）。站长审批通过后，对象被复制到 pic 桶并写入 `user_pic`，旧头像随即删除；拒绝则丢掉待审对象。**站长改自己的头像免审核**。
- **昵称 / 个签审核**：内容类命中转待审，提交时 `profile_apply.base_value` 记下旧值；通过时只在该字段仍等于锚点时才写回，用户已自己改过就跳过且不起锁定期。历史行没有 `base_value` 时以审核时读到的当前值为锚，仍能挡住读与写之间的并发修改。
- **账号管理（站长）**：分页查看所有账号、变更用户身份（需站长密码）、删除账号（保护默认账号与自身）；删除时会**级联清理该用户的作者申请记录与头像审核记录**（后者由 `avatar_apply` 的外键 `ON DELETE CASCADE` 自动完成），避免留下没有对应用户的悬挂数据。
- **注销口径**：`deleteUser(id)` 以库中最新 `username` 条件删行（并发改名则重读重试），再用该登录名清 Redis 令牌，避免清错会话键。

### 3. 文章模块（ArticleController / ArticleServiceImpl）

- **列表排序**：文章管理的发布时间列可点表头在升 / 降序间切换；排序参数 `timeOrder`（1 升序 / -1 降序）由前端随筛选、翻页一起带上，只有「重置」或刷新页面才清。默认顺序不变（作者列表按「最后改动」倒序；站长列表在筛待审时命中违禁词的排前面）；显式按发布时间排序时覆盖默认顺序，公开首页的排序逻辑不动。
- **新增/更新**：标题 + 内容先做敏感词校验 → 内容以 JSON 形式上传 RustFS 内容桶→ 数据库仅存文件名，读取时实时从 RustFS 拉取。
- **并发编辑走条件更新（version）**：保存与审核的 CAS 都是 `WHERE id=? AND version=<入口快照的版本>`，写入时 `version = version + 1`（浏览量不参与）。两人同时编辑、待审期间作者改稿、状态 `2→3→2` 这类 ABA，后到的一方都会落空：保存回「这篇文章刚被改过，请刷新页面后重新提交」并回收自己刚上传的对象，审核回「文章可能刚被修改，请刷新后重试」。版本由 `ArticleSnapshot` 从请求入口带入（`findArticleMetaById` 是轻量读，不拉正文），service 内不再查库。
- **标题在同一作者内唯一**（`uk_user_title`）：应用层按 `(create_user, title)` 查重，并发冲突由唯一索引兜底并转成友好提示；不同作者可以同名。
- **删除文章**：`deleteArticle(id)` 以库中最新记录为准，按 `version` CAS 删行（并发保存则重读重试），再按最终快照清理封面与正文对象，避免调用方旧快照留下孤儿对象。
- **标题 1-30 字符，允许中间空格、首尾不能是空格**
- **目标状态由服务端决定**：请求体里的 `state` 只当作「草稿 / 提交」的意图（`Service/Support/ArticlePublishPolicy.resolveTargetState`），作者只能落到草稿(0) 或送审(2)，只有站长才能直接发布(1)。取值不在 `{0,1,2,3}` 内报「非合理值！」。状态常量统一在 `constant/ArticleState`，Java 判断、Mapper SQL 与前端 `constants/articleState.js` 都引用它。
- **命中违禁词时目标状态被强制改成待审,草稿例外**：草稿不进敏感词监测，只有送审 / 发布才判定。
- **目标状态与当前一致时跳过状态机**（例如已在待审的稿子再保存）：这不是状态流转，否则会误报「当前文章状态不允许该操作！」。
- **版本探针（冲突提前提示）**：`GET /article/version/{id}`与 `POST /article/versions`只回 `version / state / updateTime`，供编辑抽屉与审核列表轮询；前端 15s 一次、页面隐藏时暂停，发现版本变化就禁用保存/审核并提示刷新，避免「作者改完才发现审完了」或「站长审完才发现稿被改过」。真正的并发仍由提交时的 `version` CAS 兜底。
  - **多审核**：两个站长同时开着列表时，先点的成功；后点的在轮询里会看到该行变成「已被处理」，若在同一窗口期内点下去，`updateState` 的 CAS 落空后按**最新状态**归因：状态没变（版本变了）→「文章内容刚被修改」；作者把已发布文章改稿重投（1→2）→「作者已重新提交稿件」；作者撤回为草稿 →「作者已把文章撤回为草稿」；其余状态变化才是「这篇文章已被其他站长处理」。
- **审核占用（防两人同时审）**：`POST /article/review-lock/{id}` 在站长进入预览/点审核时占用该篇，`DELETE /article/review-lock/{id}` 在离开或审核成功时释放；占用期间其他人会收到「当前文章审核工作已有其他审核介入」。放弃审核或进程退出靠 TTL 自然过期；Redis 故障时 fail-open（放行），真正的并发仍由 `version` CAS 兜底。
- **封面**：**随文章一次性 multipart 提交**（`POST /article/add`、`PATCH /article/update/{id}` 接收 `article` JSON + 可选 `cover` 文件），不再有独立的封面上传端点。
  - 带文件 → 上传新图，**对象名由服务端生成**，写库成功后旧封面才被删除。
  - 不带文件且 `coverImg` 为空串 → 删除封面（写库成功后删对象）。
  - 不带文件且 `coverImg` 为 null 或其它值 → **回退为库中原值**，客户端无法指定任意 key。
  - 写库失败时回收本次上传的新文件，DB 与对象存储始终保持一致。
- **正文图片限额**：正文图片仍是 base64 内联，保存时在 `RichTextCleaner.cleanToSafeHtml` 之后、上传正文对象之前由 `Utils/BodyImageLimits.check` 校验：单张 400KB、单篇 5MB（均按 base64 长度）、最多 15 张；只统计位图 `data:` 图片，外链与 SVG 不计。超限抛 `BodyImageLimitException`，由 `GlobalExceptionHandler` 转成 `{"content": "…"}` 字段错误（前端显示在正文表单项下），不会走到 multipart 的 413；校验在任何上传之前，不会产生孤儿对象。数字与前端 `utils/bodyImages.js` 成对修改。
  - **multipart 上限要装得下正文 JSON**：前端把正文装在 Blob 里传，带 filename，会按**文件部件**算，所以 `max-file-size` 同时是正文 JSON 的上限——已从 3MB 提到 **8MB**（5MB 图片 + JSON 开销约 5.5MB）；`max-request-size` 保持 10MB；封面改在 Controller 限 **3MB**（`coverTooLarge`，字段 `cover`）；真撞上请求上限时 `MaxUploadSizeExceededException` 回「提交内容过大，请压缩图片或减少图片数量后重试」，不再落到兜底的「服务器出错」。
- **审核**：站长通过 `assess` 接口审核，只接受目标 `1`（通过）/ `3`（驳回）；先校验前置状态（只允许 `2→1`、`2→3`、`1→3`；`0→1` 与 `1→1` 不属于审核动作），再用入口快照的 `version` 条件更新 —— 作者在审阅期间改过稿，审核会落空而不是发布新正文。
  - `assess` 可带 `version`（前端传审阅那一行的版本）；不带时回退到本次请求入口读到的版本。
  - **驳回必须写理由**（`rejectReason` 请求参数，接口与 service 各校验一次空白），理由会展示给作者：`article.reject_reason`，超 200 字截断。通过发布、作者重新保存/重投都会清空它，避免「已发布」还挂着旧理由。
  - 理由是**服务端算**的：`articleAddOrUpdate` 落库前强制 `reject_reason = null`，作者无法借保存请求把它改掉。
- **删除**：级联删除 RustFS 图片/内容文件 + 清理 Redis 浏览量 + 删除数据库记录。
- **正文时光机（版本历史）**：存取最近10次**已发布**的版本标题和正文，只读，无恢复到先前版本的功能。

### 4. 分类模块（CategoryController / CategoryServiceImpl）

作者创建分类，支持增删改查；**更新与删除均校验**。分类名全局唯一（`uk_category_name`）。更新按「进入接口时读到的 `update_time`」条件更新，两个窗口并发改名时后到者落空并提示刷新。文章关联分类外键，分类删除后文章 `category_id` 置空。

### 5. 评论模块（ArticleController / ArticleServiceImpl）

- 登录读者可评论，评论内容经敏感词过滤，长度 ≤ 200。
- **分级删除**：站长删任意评论；作者删自己文章下的评论；读者删自己的评论。

### 6. 敏感词过滤（AhoCorasickUtil + SyncSensitiveWordLoader）

- 采用 **Aho-Corasick** 自动机，一次遍历文本即可匹配所有敏感词。
- 词库支持**热更新**：外部词库 `res/sensitive_words.txt`，
  **外部优先、缺失或读取失败时降级到 jar 内置词表**（`src/main/resources/sensitive_words.txt`）。
  默认 30 分钟检测一次修改时间，变化则重建自动机；**改词库不用重启、也不用重建镜像**。详见下方「敏感词库（外部优先）」。
- 文章标题 + 内容（富文本清洗后）与评论均做敏感词校验。
- **匹配前先归一化**（`Utils/TextNormalizer`）：去掉空白与零宽字符 → 全角 ASCII 压半角 → 统一小写。AC 是**逐字符精确匹配**，`赌 博` / `赌　博` / `赌&#8203;博` 这类插了干扰字符的写在归一化之前一条都命中不了——这是词表最容易绕过的一环。归一化只作用于**送进匹配的那份副本**，落库原文与返回给作者的文本都不变（命中记录的是词，与位置无关）。
- **文章命中后不再驳回，而是「落待审 + 打标 + 优先审核」**：判定从「方法开头直接返回错误」挪到了目标状态确定之后，命中时把目标强制改成 `2`，**站长自己发布也不例外**。`sensitive_hit` 记「是否命中」（排序与筛选用），`sensitive_words` 记「命中了哪些词」——后者是审核人判断「误伤还是真违规」的唯一依据。**标记每次写入都重算**，作者把词改掉后重投会自动清零。
- **审核列表只在筛「待审核」时按 `sensitive_hit desc` 优先排序**（`ArticleMapper` 里用 `<script>` + `<if test='state != null and state == 2'>` 插排序键，其余视图保持时间序）。必须服务端排——列表是分页的，前端排序只作用于当前页。
- **这两个字段只回给站长**：`Article.hideSensitiveDetail()` 在作者自己的列表、公开列表、单篇详情三处清洗。返回给作者等于把词库逐条告诉他，他就能绕着写；前端也只对站长弹「已转入待审」的提示。

### 7. 富文本清洗（RichTextCleaner / TextExtractor）

基于 jsoup 清洗富文本：移除 `<script>/<style>` 与图片标签、base64 图片，块级标签转换行，压缩空白，输出纯文本用于敏感词校验与文章摘要展示。

> **摘要会先剔掉公式段**：认 `$$..$$` / `\[..\]` / `\(..\)` 三种分隔符，与前端展示端同一套；**不认单独的 `$..$`**——它会把「价格 $5 到 $10」这类正文一起吃掉。LaTeX 原文留在列表卡上只是噪声，规则写在 `TextExtractor.MATH_SEGMENT` 上，用例见 `TextExtractorTest`。

另提供 `cleanToSafeHtml()` 做**白名单清洗并保留 HTML**，用于落库与回显：基于 `Safelist.relaxed()`，额外放行 `figure/figcaption/hr` 与 `:all` 的 `class`、`img` 的 `alt/width/height`、`a` 的 `target/rel`，协议限 `http/https`（外链另加 `mailto`）。

> **表格标签本就在白名单里**：`Safelist.relaxed()` 自带 `table/thead/tbody/tfoot/tr/td/th/caption/col/colgroup`，所以正文里那个只读表格块（`<div class="ql-table-embed"><table>…`，见前端 README「正文」一节）**后端一行都不用改**；用例 `RichTextCleanerTableTest` 盯着这条。顺带记下：`contenteditable` 不在白名单里，会被削掉——编辑器侧由 blot 的 `create()` 自己加回来，不影响展示。

**存前与读时两头都清洗**：`articleAddOrUpdate` 落库前洗一次；三处读取走 `readCleanContent()`，`AgentSyncTask` 同步给 agent 前也洗。这样历史脏数据在**读时**同样被拦住，不必手工洗存量。

### 8. 对象存储（RustFsUtil）

基于 AWS S3 SDK 封装，按业务分三个桶：`图片桶（pic）`、`内容桶（content）`、`头像桶（avatar）`。图片访问通过 `S3Presigner` 生成 3 天有效期的预签名 URL，并缓存至 Redis 减少签名开销。

桶名不是写死的：由 `RUSTFS_PIC_BUCKET` / `RUSTFS_CONTENT_BUCKET` / `RUSTFS_AVATAR_BUCKET` 统一驱动（`.env` → compose → 容器配置 `application-container.yml` 里的 `${RUSTFS_*_BUCKET:...}` 占位符）。**建桶（`rustfs-init`）与后端读写用的是同一组值**，改就一起改，避免「桶建成新名字、后端仍连旧名字」。

> **两个地址各管一头**：`S3.endpoint` 只用来签预签名 URL——它会被写进 URL 的 host，所以必须是**浏览器能访问到的地址**（上公网就是对象存储的对外域名）；`S3.internalEndpoint` 是**服务端自己读写对象**的地址，留空则与前者同值。

对象归属由**类型字符串**决定，而不是散落的桶名常量：`json` → content、`image` → pic、`avatar` → avatar，`upload` / `delete` / `exists` / `getPciUrl` / `getThumbUrl` / `generateThumbFor` 都按它解析目标桶。预签名的 Redis 缓存键是 `桶名:对象名`——两个桶可能出现同名对象。

**缩略图机制**：上传图片时自动生成缩略图（Thumbnailator 等比缩放至 400px 宽，JPEG 质量 0.8），以 `thumb_` 前缀与原图同桶存储；删除图片时连带删除缩略图。封面、头像、评论头像、作者卡头像均返回缩略图 URL（`*ThumbSrc`），列表/小尺寸展示用缩略图、详情/预览用原图。存量图片可通过 `thumbnail.backfill.enabled=true` 启动时一次性补齐（无封面/头像的记录自动跳过）。

**孤儿对象对账（`ObjectReconcileTask` + `Service/Support/ObjectReconcileService`）**：每天凌晨把三个桶和 MySQL 的引用清单对一遍，删「没人引用、且超过 `graceHours`（默认 24h）」的对象。

- 白名单：content 桶按每篇文章的 `max(1, cv-9)..cv` 加草稿槽展开；pic 桶收封面、`user.user_pic`、`comments.user_pic` 及各自的 `thumb_`；avatar 桶只收 `status=0` 的待审头像。
- 只做正向清理：库里有、对象没有（缩略图生成失败等）只计数不修。
- 三种配置：`dryRun`（默认 true，只出报表）、`deleteLimit`（单轮上限）、`abortRatio`（孤儿占比超阈值本轮不删）。
- 形态白名单：content 只认 `_v{n}.json` 与迁移前的老对象名 `时间戳-用户id[-随机8位].json`；图片只认常见扩展名，其它形态只报告。
- 开关与参数：`rustfs.reconcile.{enabled,cron,dryRun,graceHours,deleteLimit,abortRatio}`，四份配置同步。

### 9. 浏览量统计（SyncRedisToDbTask）

```mermaid
flowchart LR
    A[读者浏览文章] -->|addViews| B[Redis Hash 累加<br/>article:view]
    B -->|每 10 分钟定时任务| C[Lua 累加合并进 :processing]
    C --> D[批量 batchAddViews 写回 MySQL]
    D --> E[清空 Top10 缓存]
```

- 同一用户（登录用户或 IP+UA 标识）24 小时内对同一文章只计一次（去重键存 Redis）。
- 热门文章 Top10 结果缓存 5 分钟。

### 10. 全局异常处理（GlobalExceptionHandler）

自定义异常捕获器，统一封装异常为 `Result` 格式返回，前端 `request.js` 响应拦截器据此提示，401 时提示「登录已失效」并跳转首页（凭证在 Cookie 里，由后端清除）。

异常类本身放在 `com.articleTraceBack.exception`：`BusinessException`（业务失败，带字段与 payload）、`NotLoggedInException` / `SessionExpiredException`（401 的两种情形）与 `ForbiddenException`（403）；处理器仍留在 `Utils/*`。

> ⚠️ **它会把 `405 Method Not Allowed` 也包成 `HTTP 200 + code:1`**。所以改后端 HTTP 方法时必须同步改前端调用方，且前端不能只看状态码判断成败——否则会像登出那样**静默失败**（Cookie 没清，用户却以为已退出）。

| 异常 | 返回 |
|---|---|
| `BusinessException`（含 `BodyImageLimitException` / `ArticleConcurrentEditException`） | **按异常携带的字段名**返回 `{field: 文案}`，没有字段名时落 `error` |
| `MethodArgumentNotValidException` / `HandlerMethodValidationException` | 按字段汇总校验错误 || `MissingServletRequestParameterException` | 「参数缺失！」 |
| `HttpMediaTypeNotSupportedException` | 不支持的媒体类型 + 支持的列表 |
| `HttpMessageNotReadableException` | **保留原始解析失败原因**（见下） |
| `MethodArgumentTypeMismatchException` | 类型不匹配提示 |
| `NotLoggedInException` | **401** + `{error:"未登录！", expired:false}`——无令牌 / 令牌无法解析 |
| `SessionExpiredException` | **401** + `{error:"登录已过期，请重新登录", expired:true}`——JWT 到期，或 Redis 里的令牌已被清掉/顶掉 |
| `ForbiddenException` | **403** + `{error:"无权访问！"}`——身份有效但角色不允许访问该 URL |
| `DuplicateKeyException` | 唯一约束冲突的统一提示 |
| `DataIntegrityViolationException` | 外键/长度/非空等约束的统一提示 |
| `Exception` | 兜底，统一结构，不把堆栈甩给调用方 |


> **业务失败统一抛 `BusinessException`，由这里唯一出口返回**：写操作不再用 `boolean` 表示失败，成功返回 `void`，预期内的失败 `throw new BusinessException(field, 文案)`（登录的 `needCaptcha` / `remaining` / `blocked` 走 `payload` 一并带回）；Controller 只保留入口校验，同样用抛异常表达。查询/判断类（`canTransfer`、`verify`、`owns`、`update` 的内部结果）继续返回 `boolean`。各模块已迁移完；**空列表不再是错误**：`/article/list`、`/article/public/list`、`/article/{articleId}/comments`、`/user/accountManage` 都返回 `code=0` + 空页，由前端渲染空状态。

### 11. 管理员自动初始化（AdminInitializer）

启动时若配置了 `enableAutoConfig=true` 且默认站长账号不存在，则自动创建 `type=0` 的站长账号。

## 与 article_trace_agent 的对接（gRPC）

后端通过 gRPC 与独立的 Python 检索问答微服务 `article_trace_agent` 通信，契约见 [src/main/proto/article_agent.proto](src/main/proto/article_agent.proto)。

### 可插拔开关与降级

agent 是**可选**依赖，由 `rpc.agent.enabled`（默认 `true`）统一控制。关闭时 Java 侧全部相关行为安全降级，主业务（文章增删改查、登录、注销、评论等）不受任何影响：

| 组件 | 关闭时行为 |
|---|---|
| `ArticleAgentClient` | 不建 gRPC channel；所有 RPC 直接返回失败态，不尝试连接 |
| `AgentController` | 接口保留但返回明确提示：`/ask` → SSE `error("AI 助手未启用")`；会话接口 → `Result.error("AI 助手未启用")`；`/health` → `{enabled:false, ok:false}` |
| `AgentSyncTask` | 两个定时任务直接返回，不读取/推送 Redis 待处理集合 |
| `ArticleServiceImpl` | 文章增删改审核时**照常写入** Redis 待同步集合——意向先落队列，agent 关着也照记（删除意向丢一次，索引里就永久留一条幽灵；集合按文章 id 去重，无消费者也不会无界增长） |
| `AgentSessionService` | 不写会话索引；`clearAll` 仍清掉本地索引残留（不调 RPC） |
| `AgentRecall`（公开列表搜索） | 召回直接返回 `null` → 公开列表降级为**标题匹配**（`/article/public/list` 照常可用，响应 `mode=title`） |

> 关闭期间的文章变更照常进同步队列，重新启用后由增量同步消费；即便队列被清掉，全量对账的**幽灵条目清理**（`ListIds`）也能兜回来。
>
> 总开关打开后，agent 仍会自查 LLM：生成模型未配置或端点不可达时，`/ask` 与会话接口返回「AI 助手未启用」且不创建会话；公开列表的站内搜索不受影响（不需要 LLM）。

### 站内搜索与降级

搜索没有单独的接口，直接走公开列表 `GET /article/public/list`：前端一直在传 `search` / `searchType`，由服务端选路。

| 请求 | 行为 | `mode` |
|---|---|---|
| 没有 `search` | 现有 SQL 列表（分类 / 作者筛选不变） | `null` |
| 有 `search` + `searchType=1`（作者） | 现有 SQL 昵称匹配 | `null` |
| 有 `search` + `searchType=0` 或未传 | agent 可用 → `Search` 召回（BM25 + 向量 + RRF），按召回顺序回表 | `hybrid` |
| 同上，但 agent 关闭 / 超时（800 ms）/ 报错 / 熔断中 | 标题 `LIKE` 匹配（仅已发布），按默认排序 | `title` |

- **带词但没类型时按标题处理**：SQL 里 `searchType` 为 null 会让条件整体放行，等于没搜。
- **作者页带词不走召回**：`nickName` 非空时直接走 SQL——agent 没有作者维度，召回后再筛会把结果砍碎。
- **降级不是异常**：两条路径都返回 200，`mode` 告诉前端当前只能按标题匹配。
- **回表过滤**：召回结果按 id 回表时只取 `state=1`，索引里残留的已下线文章自然丢掉；分类条件回表再兜一次。
- **摘要来源**：混合路径用召回片段填 `content`（不读对象存储）；标题路径仍读 RustFS 取 100 字。
- **召回上限**：Top 50，分页在内存里做；标题路径走 SQL 分页。

### 契约方法

| 方法 | 方向 | 作用 |
|---|---|---|
| `IngestArticle` | Java → agent | 单篇推送/覆盖（按 article.id 幂等）。**Java 侧未使用**，批量场景走 `BatchIngestArticles` |
| `BatchIngestArticles` | Java → agent | 批量推送/覆盖 |
| `DeleteArticles` | Java → agent | 删除若干篇（下线/删除时） |
| `SyncArticles` | Java → agent | 全量/增量流式同步（客户端流式）。**Java 侧未使用**，对账走 `BatchIngestArticles` + `DeleteArticles` |
| `Ask` | Java ⇄ agent | 检索 + LLM 流式生成答案（服务端流式） |
| `Search` | Java → agent | **只召回不生成**的站内搜索（BM25 + 向量 + RRF）。agent 关闭 / 超时 / 索引为空时，Java 侧降级为标题匹配 |
| `ListSessions` | Java → agent | 列出会话（可选按 session_ids 过滤） |
| `GetSessionMessages` | Java → agent | 获取会话历史消息 |
| `DeleteSession` | Java → agent | 删除会话 |
| `ListIds` | Java → agent | 列出已索引文章 id（全量对账据此清理幽灵条目）|
| `Health` | Java → agent | 健康探活 + 入库统计 |

### 知识库同步机制（写链路）

业务侧**不直接推送**，而是把待处理的文章 id 写入 Redis，由定时任务统一批量推送，
避免每篇一次实时推送导致频繁的 BM25 索引重建与知识库 IO。

```mermaid
flowchart LR
    A[文章增删改/审核] -->|SADD 文章id| B[Redis Set<br/>ingest:pending / delete:pending]
    B -->|每 5 分钟| C[批量读 id]
    C -->|id 查 MySQL + 读 RustFS 正文| D[组装完整 Article]
    D -->|按 batchSize 分批| E[BatchIngest / Delete]
    E -->|成功| F[SREM 清 Redis]
    E -->|失败| B
    G[每天凌晨 1 点] -->|查全部 state=1| H[分批重推 幂等覆盖]
    E --> P[article_trace_agent]
    H --> P
```

- **实时标记**（`ArticleServiceImpl`）：`articleAddOrUpdate` / `updateState` / `deleteById` 成功后，只把文章 id `SADD` 到 Redis（`agent:ingest:pending` 或 `agent:delete:pending`），不查正文、不调 RPC。
- **增量同步**（`AgentSyncTask.syncPendingUpdates`，每 5 分钟）：读 Redis 待处理 id → 先删后增 → 用 id 查 MySQL 元数据 + 读 RustFS 正文 → 组装完整 proto Article → 按 `batchSize` 分批推送 → **按批记录结果**：只把成功的 id 从 Redis 移出，失败的批次保留重试（一批超时不会让前面已入库的再推一遍）。
- **全量对账**（`AgentSyncTask.fullSync`，每天凌晨 1 点）：兜底机制，查询全部 `state=1` 文章重新推送（agent 侧按 article.id 幂等覆盖），并调 `ListIds` 拿回索引清单，**删掉库里已不是「已发布」的幽灵 id**（已删除/下架的文章不会再被问答命中）。库里一篇已发布都没有时同样走清理。
- **幂等与冲突**：`markIngestPending` / `markDeletePending` 互相移除对方集合中的同 id，保证「后到操作覆盖先到操作」。
- **旁路容错**：所有 Redis 写入与 RPC 调用均 try-catch + 日志，agent 不可用不影响主业务。
- **共享密钥**：`rpc.agent.sharedKey`（env `AGENT_SHARED_KEY`）非空时，`AgentAuthInterceptor` 给每个 RPC 附 `x-agent-key` metadata。
  agent 侧是**单向**判断：自己配了密钥就校验、没配就不校验。所以**部署顺序是先配 Java（客户端）再配 agent（服务端）**——
  反过来（agent 已配、Java 侧还空着）会让全部 RPC 收到 `UNAUTHENTICATED`，AI 功能整片静默降级、只在日志里看得见。

> **BM25 重建说明**：agent 侧采用「脏标记 + 惰性重建」——每批 ingest 只置脏标记，BM25 索引在下次检索前才重建一次，因此 Java 侧分多批推送**不会**导致多次重建。

### 超时与批次（可配）


| 配置 | 默认 | 含义 |
|---|---|---|
| `rpc.agent.timeoutSeconds`（`AGENT_TIMEOUT_SECONDS`） | 5 | 普通 RPC：删除 / 会话 / 健康 |
| `rpc.agent.batchIngestTimeoutSeconds`（`AGENT_BATCH_INGEST_TIMEOUT_SECONDS`） | 30 | 批量入库：切块 + embedding + 写索引 |
| `rpc.agent.reconcileTimeoutSeconds`（`AGENT_RECONCILE_TIMEOUT_SECONDS`） | 60 | 全量对账 `ListIds`（遍历整份索引） |
| `rpc.agent.searchTimeoutMillis`（`AGENT_SEARCH_TIMEOUT_MS`） | 800 | 站内搜索，超时降级标题匹配 |
| `rpc.agent.sync.batchSize`（`AGENT_SYNC_BATCH_SIZE`） | 100 | 每批推送文章数，慢设备建议 10~20 |


调度与并发：

- **调度线程池** `SCHEDULING_POOL_SIZE`（默认 3）：Spring 默认只有 1 个 `@Scheduled` 线程，一次 agent 同步若跑几十秒，会连带把浏览量回写、邮件重试、词库刷新一起堵住。池放大后不同任务可以并行；同一个任务 Spring 是「跑完才排下一次」，不会重叠，`AgentSyncTask` 里的 CAS 标记只是换调度器时的防御。
- **搜索并发闸门**：`AgentRecall` 最多同时 4 个召回，满了直接降级标题匹配，避免请求在 Tomcat 线程里排队等手机。

### 客户端封装

`ArticleAgentClient`（`@Component`）统一管理 gRPC Channel 与 stub，所有方法带 deadline 并捕获异常（deadline 全部可配，见上节；`listIds` 走对账类超时）；配置了 `rpc.agent.sharedKey` 时给 stub 挂上 `AgentAuthInterceptor`；`askStream` 返回服务端流式迭代器；`ArticleProtoMapper` 负责 Java `Article` 实体与 proto 消息的双向转换（含状态枚举、时间格式化）。

### 会话管理（多轮对话）

会话历史由 `article_trace_agent` 侧持久化（jsonl），Java 侧由 `AgentSessionService` 维护「用户 ↔ 会话」归属索引（Redis Set `agent:session:user:{userId}`，前缀可配）实现按用户隔离：

- **首次问答**：前端不传 `sessionId`，agent 生成 UUID 并通过 `AskStreamChunk.session_id` 回传，`AgentController` 将其记入当前用户的 Redis Set，并以 SSE `session` 事件转发给前端；前端保存后，后续问答带上该 `sessionId` 即维持多轮上下文。
- **会话列表 / 历史 / 删除**：分别对应 `ListSessions` / `GetSessionMessages` / `DeleteSession` RPC，均按当前登录用户隔离（列表只查该用户映射到的会话，历史/删除先校验归属）。
- **注销清理**：账号注销（`UserServiceImpl.deleteUser`）后调用 `AgentSessionService.clearAll`，先逐个删除 agent 侧会话，再清空索引，避免残留。
- **索引不设 TTL**：它指向 agent 侧持久保存的会话记录，过期会导致用户凭空看不到历史会话，因此清理只发生在显式删除（用户删会话 / 账号注销）。

### 站内通知与邮件投递

分两层：`EmailUtil`（纯发信基础）与 `NotificationService`（业务通知门面）。

**① 发信基础 `EmailUtil`**

- `sendText(to, subject, content)`：纯文本单载体
- `sendMultipart(to, subject, text, html)`：一封邮件同时携带两种载体（`multipart/alternative`），
  由客户端择一显示——支持 HTML 的渲染富文本，纯文本客户端回落到 `text`
- 发送失败只记日志并返回 `false`，不影响调用方主流程
- 链路测试：`mvn test -Dtest=EmailUtilTest -Dmail.to=your@mail.com`（未指定收件人自动跳过）

**邮件模板**：正文不再硬编码在 Service 里，放在 `resources/templates/email/` 下，
同名模板有 `.html`（富文本）与 `.txt`（纯文本兜底）两份，占位符写作双花括号。渲染由
`EmailTemplateUtil` 完成；未提供值的占位符原样保留，便于上线前发现漏配。

**HTML 转义由调用层负责**：`EmailTemplateUtil` 自身不做转义（它对内容来源一无所知）。
`NotificationServiceImpl` 在渲染前**只对 HTML 载体**转义，纯文本载体按原样输出——
两个载体若共用一份变量表，纯文本客户端就会看到 `&lt;b&gt;` 这类字面量。
模板里的 logo 地址来自 `email.logoUrl`，**必须是公网可访问的绝对 URL**。
推荐把 logo 放在前端 `public/` 下（仓库已内置 `article_trace_front/public/logo2.png`），
构建后由 Nginx 直接托管，配置 `MAIL_LOGO_URL=https://你的域名/logo2.png` 即可；
换图只需替换 `public/` 下那个文件并重新构建，后端无需改动。

**② 通知门面 `NotificationService`**

业务只调这一个入口。场景键、站内信类型、默认渠道与邮件模板统一在 `constant/NotifyScene`；投递渠道由 `notification.scenes` 按场景覆盖（`inbox` / `mail` / `both` / `none`），yml 未配置时用场景默认渠道而不是一律回落 inbox：

| 方法 | 作用 |
|---|---|
| `notify(receiverId, scene, title, content)` | 给单个用户发通知（站内 + 可选邮件）|
| `notify(…, mailTemplate, templateVars)` | 同上，但邮件按模板渲染双载体；业务变量传**原始值**，转义由本服务做 |
| `notifyRole(roleType, scene, title, content)` | 发给某角色全部用户（逐人一条）|
| `listByReceiver(receiverId, type, pageNum, pageSize)` | 分页查询，`type` 可选 `system` / `audit`（审核：头像 / 作者申请 / 资料）/ `report`（null 查全部）；合并前的 `apply` / `avatar` 会被映射到 `audit` |
| `unreadCount(receiverId)` | 未读数 |
| `markRead(receiverId, id)` / `markAllRead(receiverId)` | 标记已读 |
| `delete(receiverId, id)` | 删除单条（以「id + receiver_id」双条件限定，删不到别人的）|
| `cleanupExpired(keepDays)` | 清理超过 N 天的站内信（定时任务调用）|

**登录到期提醒**（`Service/Support/SessionExpiryNotifier`）：前端铃铛每 60 秒轮询 `/notification/unreadCount`，后端顺带读一次会话剩余 TTL，在 **6 小时 / 1 小时** 两档各发一条站内信（场景 `session-expire`，仅 inbox）。剩余不足 1 小时时只发 1 小时档；去重标记按「token 哈希 + 档位」写 Redis（TTL 跟随会话），多标签页并发轮询也只发一条，重新登录换 token 后会重新提醒。站内信标题统一以「【登录提醒】」开头，正文提示未保存草稿留在本地。

**调用方不感知成败**：全流程 try-catch，失败只记日志，绝不影响主业务。

**③ 邮件投递链路**

```
notify(...) → mailService.send(to, subject, content)      # 先落库 notification_mail(pending)
                                                          # 四参重载可带 contentHtml（双载体）
            → MailServiceImpl.submit() → mailExecutor.execute(deliver)  # 显式提交线程池（非 @Async）
            → EmailUtil 发信 → 回写 status=sent / failed(失败次数+1)
MailRetryTask（每 10 分钟）→ 扫描三类：failed 未超限 / pending 卡住 / sending 卡住（sending_since 超阈值）
                            → 逐条条件更新领成 sending 并刷新 sending_since（**真实值变更**才算领到）
                            → 再重投领到手的记录
```

- **落库先行**：即使异步任务被丢弃，记录仍在库里，重试任务能补 → 不丢邮件
- **领取必须排他**：`sending` 行的领取条件带上「`sending_since` 为空或早于阈值」，并把 `sending_since` 刷成当前时刻。
  只按 `status` 匹配等于「匹配但值不变」的更新，而驱动默认按 CLIENT_FOUND_ROWS 语义返回 1——重叠的两次扫描
  会把同一封信投两遍（2026-10-19 二轮复核发现并修复）。
- **重试上限**：默认 2 次重发（首次 + 2 次重试 = 最多 3 次尝试），超限停止并留日志（避免打爆 SMTP 日限额）
- **邮箱为空则跳过邮件渠道**，只投站内并记日志
- 测试：`mvn test -Dtest=MailServiceTest -Dmail.to=your@mail.com`

**④ 站内信清理**

`NotificationCleanupTask` 每天凌晨 3 点删除 **30 天前**的站内信（**无论是否已读**），保留天数与 cron 由 `notification.cleanup.*` 配置；清理按 `create_time` 过滤，依赖 `notification` 表上的 `create_time` 索引。

> 投递**不走 `@Async`**：`send()` 与 `retryFailed()` 都在 `MailServiceImpl` 内部触发投递，而 `@Async` 依赖 Spring 代理，同类自调用不会异步（会退化成阻塞业务线程的同步发信）。所以这里直接向线程池 `execute` 提交。

### 配置

```yaml
spring:
  mail:
    host: ${MAIL_HOST:smtp.qq.com}    # SMTP 服务器
    port: ${MAIL_PORT:465}            # 465=SMTPS；587 用 STARTTLS
    username: ${MAIL_USERNAME}        # 发件邮箱
    password: ${MAIL_PASSWORD}        # SMTP 授权码（非邮箱登录密码）
rpc:
  agent:
    enabled: true                     # 总开关：false 时 agent 全部降级（不建连、不写同步/会话数据）
    host: ${AGENT_HOST:localhost}     # agent gRPC 服务地址
    port: ${AGENT_PORT:50051}         # agent gRPC 端口
    sessionKeyPrefix: "agent:session:user:"  # 用户↔会话索引 key 前缀
    sync:
      enabled: true                   # 是否启用知识库定时同步
      cron: "0 */5 * * * ?"           # 增量同步：每 5 分钟
      fullSyncCron: "0 0 1 * * ?"     # 全量对账：每天凌晨 1 点
      batchSize: 100                   # 每批最多推送文章数
      # 待入库 / 待删除文章 id 集合默认值见 RedisKeys.AGENT_INGEST_SET / AGENT_DELETE_SET，
      # 需要覆盖时再加 ingestKey / deleteKey
email:
  from: ${MAIL_FROM:}                # 发件人，留空则用 spring.mail.username
  subjectPrefix: "[文迹]"            # 邮件主题前缀
  logoUrl: ${MAIL_LOGO_URL:}         # 邮件模板 logo 地址（须公网可达的绝对 URL）
review-remind:
  cron: "0 0 0/12 * * ?"           # 每 12 小时检查五类待审（文章/头像/作者申请/资料/举报），有则提醒站长
notification:
  scenes:                            # 场景 → 渠道: inbox(仅站内) / mail(仅邮件) / both / none
    author-apply-submitted: both
    author-apply-approved: inbox
    author-apply-rejected: inbox
    article-remind: mail
    author-apply-remind: mail
    avatar-submitted: both
    avatar-approved: inbox
    avatar-rejected: both
    avatar-remind: mail
    profile-remind: mail
    report-remind: mail
    profile-approved: inbox
    profile-rejected: both
    report-submitted: both
    report-handled: inbox
    report-rejected: inbox
    report-notice: inbox
    email-code: mail
    session-expire: inbox      # 登录到期提醒：铃铛轮询时检查剩余 TTL，6h / 1h 各提醒一次
  defaultChannel: inbox              # 未配置场景的默认渠道
  mail:
    enabled: true                    # 邮件渠道总开关（false 时 mail/both 降级为仅站内）
    maxRetry: 2                      # 最多重发次数
    retryCron: "0 */10 * * * ?"      # 失败邮件重试扫描
  cleanup:
    cron: "0 0 3 * * ?"              # 站内信清理：每天凌晨 3 点
    keepDays: 30                     # 保留 30 天（无论是否已读）
```

> **类型合并（2026-09-23）**：站内信类型由 `system / apply / avatar / report` 合并为 `system / audit / report`
> ——头像、作者申请、资料（昵称、个签）都归 `audit`，铃铛里筛「审核」一次看完。
> 老库执行一次：`UPDATE notification SET type='audit' WHERE type IN ('apply','avatar');`
> （代码侧 `apply` / `avatar` 也会被映射到 `audit`，漏迁移也不会筛不到，但新库里不该再有旧值。）

### 12. 验证码与登录防护

**① 邮箱验证码 `EmailCodeService`**

- 场景常量隔离：`SCENE_REGISTER`（注册）/ `SCENE_RESET`（找回密码），Redis key 为 `email:code:{scene}:{email}`。
- **6 位数字、5 分钟有效**；同一邮箱 **60 秒发送冷却**（`setIfAbsent` 抢占，防止刷验证码）。
- **一次性消费**：只有比对成功才删除 key，**输错不消费**（5 分钟内可反复重填，对手填场景更友好）。
- **失败计数 + 作废 + 锁定**（堵撞库）：输错累计 **5 次**即**删除验证码**并锁定该邮箱 **5 分钟**。
- **来源限流**：同一 IP+UA 每分钟最多 **30 次**校验（`email:code:client:{key}`），防止脚本换着邮箱扫。
- 上述「来源限流 → 锁定判定 → 比对 → 计数 → 作废/上锁」**全在一次 Redis Lua 内完成**，靠 Redis 单线程执行保证并发唯一性（在 Java 里读-改-写会两条线程同时读到同一个计数值）；顺带也消掉了「`INCR` 与 `EXPIRE` 之间进程退出 → 计数永不过期」那个窗口。
- 结果码：`CODE_OK(1)` / `CODE_WRONG(0)` / `CODE_EXHAUSTED(-1)` / `CODE_LOCKED(-2)` / `CODE_RATE_LIMITED(-3)`，调用方据此给出带剩余时长的提示。

**② 图形验证码 `CaptchaService`**（easy-captcha + Redis）

- `GET /user/captcha` → `{captchaId, image}`，`image` 带 `data:image/png;base64,` 前缀，前端可直接给 `img src`。
- **4 位、2 分钟有效**；**校验一次即失效** —— 不论对错都删 key，避免被拿同一张图暴力尝试。
- 拉图限流：同一客户端指纹 **30 张/分钟**，超限返回「请求过于频繁」。

**③ 两套校验的落点差异（容易踩）**

| 场景 | 图形码在哪校验 | 邮箱码在哪校验 |
|---|---|---|
| 注册 / 找回密码 | **发码接口**（点「获取验证码」时弹窗输入）| **表单提交**时 |
| 登录（防爆破）| **登录请求**里，随表单一起提交 | — |

**④ 登录防爆破 `LoginAttemptService`**

**两个维度叠加计数**：账号名（键前缀 `u:`）与客户端指纹 `IPUtil.mixOf(request)`（= `md5(IP + "/" + UA)`），
各自一对 Redis key：

| key | 含义 | 时效 |
|---|---|---|
| `login:fail:{维度键}` | 失败计数 | **固定窗口 15 分钟**（只在首次失败设 TTL，后续失败不续期）|
| `login:block:{维度键}` | 黑名单标记 | 5 分钟 |

- 失败 **3 次**（任一维度达到）→ 登录必须附带图形验证码；失败 **10 次** → 两个维度一起进 5 分钟黑名单。
- **图形码错误不计入失败次数**（只提示并换图），否则用户图形码手抖几次就会被锁。
- 登录**成功立即清零**（两个维度都清），避免正常用户被历史失败继续累计。
- 失败响应额外带 `needCaptcha`（下次是否要图形码）与 `remaining`（距离锁定还剩几次），前端据此提示与倒计时。

### 13. 读者互动（点赞 / 收藏）

- **写直接落 MySQL**：方法并在 `ArticleServiceImpl`（不另开服务，复用文章常量与关键词归一化）里，点赞 / 收藏用单条条件插入（`insert ... select ... from article where id=? and state=1`）：未发布与不存在同一句「文章不存在！」，不泄露未发布内容；与并发删文擦肩而过的外键失败也按「文章不存在！」处理；重复操作撞唯一索引 `DuplicateKeyException` 视为幂等成功；取消仍先校验已发布，再按 `(user_id, article_id)` 幂等删。
- **计数实时 `COUNT`**：不引 Redis 缓冲（需要精确读回「我点过没有」且允许取消，量级也远小于浏览量）；详情接口把 `likeCount / favoriteCount / liked / favorited` 填进 `Article` 的瞬态字段，未登录固定 `false`；我的收藏列表在 `findMyFavorites` 的列表 SQL 里直接带出全站 `likeCount / favoriteCount`，不填 `liked / favorited`，避免返回详情页专属状态及逐条回表查统计。
- **我的收藏**：`GET /user/favorites`（挂在用户域，所有角色共用，默认需要登录）；`ArticleInteractionMapper.findMyFavorites / countMyFavorites` 联表 `article / user / category`，只返回 `a.state = 1` 且按收藏时间倒序；`search / searchType` 口径同公开列表（0 标题 / 1 作者，空串不过滤）；`total` 与列表同条件。
- **鉴权**：`/user/favorites` 与点赞 / 收藏 / 评论等写接口默认需要登录，由 `TokenCheck` 做完整三层校验（JWT + Redis + 库身份），未登录或会话失效直接 401；公开阅读接口标 `@AllowAnonymous`。
- **存量库升级**：新库由 `article_trace.sql` 初始化即包含两张表；存量库先执行 `scripts/migrate_article_interactions.sql`（`CREATE TABLE IF NOT EXISTS`，可重复执行）再发布后端，详见「部署」一节。
- 一致性取舍（为什么不照搬浏览量的 Redis 缓冲、下架收藏如何展示等）见本机 `docs/reader-interaction-plan.md`（临时开发文档，不入库）。

### 14. 长度与大小上限（单一来源）

后端定义在 `constant/ContentLimits` / `ReasonLimits` / `Utils/BodyImageLimits`，前端定义在 `constants/limits.js` / `utils/bodyImages.js`；两边修改时必须成对更新：

| 项目 | 上限 | 后端 | 前端 |
|---|---|---|---|
| 用户名 / 密码 | 15 / 72 非空白字符 | `ContentLimits.USERNAME_MAX / PASSWORD_MAX`（`User`、`RegisterUserPojo`） | `constants/limits.js`（`login.vue` / `UserResetPassword.vue`） |
| 文章标题 | 30 字符 | `ContentLimits.TITLE_MAX`（`Article @Size`） | `TITLE_MAX_LENGTH`（`ArticleManage.vue`） |
| 分类名 / 别名 | 20 / 30 字符 | `CATEGORY_NAME_MAX / CATEGORY_ALIAS_MAX`（`Category @Size`） | `CATEGORY_NAME_MAX_LENGTH / CATEGORY_ALIAS_MAX_LENGTH`（`ArticleCategory.vue`） |
| 昵称 / 个签 | 2-20 / 60 字符 | `NICKNAME_MIN / NICKNAME_MAX / SIGNATURE_MAX`（`User @Size`、`ProfileGuard`） | `NICKNAME_* / SIGNATURE_MAX_LENGTH`（`UserInfo.vue`） |
| 评论 | 200 字符 | `COMMENT_MAX`（`ArticleController.addComment`） | `COMMENT_MAX_LENGTH`（`articleInfo.vue`） |
| 举报 / 拒绝理由 | 200 字符 | `ReasonLimits.MAX_REASON_LENGTH` | `REASON_MAX_LENGTH`（`ReportButton.vue`） |
| 搜索关键词 | 50 字符（超出截断） | `SEARCH_KEYWORD_MAX`（`ArticleServiceImpl`） | — |
| 头像 / 封面 | 2MB / 3MB | `AVATAR_MAX_BYTES / COVER_MAX_BYTES`（`UserController` / `ArticleController`） | `AVATAR_MAX_SIZE / COVER_MAX_SIZE`（`UserLogo.vue` / `ArticleManage.vue`） |
| 正文图片 | 单张 400KB / 总 5MB / 15 张 | `BodyImageLimits` | `utils/bodyImages.js` |
| 批量版本查询 / 审核锁 | 50 篇 / 10 分钟 | `VERSION_BATCH_MAX / REVIEW_LOCK_MINUTES` | — |

`ContentLimitsTest` 校验测试配置的 multipart 上限能覆盖正文图片与封面；改上限时同步跑后端测试与前端构建。

## 数据库设计

数据库 `article_trace`，共 12 张表（见根目录 `article_trace.sql`）。

### `user` 用户表

| 字段 | 类型 | 说明 |
|---|---|---|
| id | int | 主键，自增 |
| username | varchar(20) | 用户名（唯一） |
| password | varchar(60) | 密码（BCrypt） |
| nickname | varchar(20) | 昵称（**允许重复**；注册未填时后端生成「文迹探索者+6 位随机串」）|
| email | varchar(128) | 邮箱（NOT NULL，唯一）|
| user_pic | varchar(128) | 头像文件名 |
| create_time / update_time / last_login | datetime | 时间戳 |
| signature | varchar(60) | 个性签名（**仅作者与站长**；与昵称共用规则层、待审表与 7 天锁定期，见审核中心）|
| type | int | 0 站长 / 1 作者 / 2 读者 |

> 索引：`username` 唯一（`username`）；`email` 唯一（`uk_email`）。
>
> **昵称不做唯一约束**——昵称重复是正常现象（按昵称查询的作者页取首条）。邮箱则是必填项：注册时 `RegisterUserPojo` 校验，改资料时 `User` 的 `@NotEmpty(groups = update.class)` 校验，DB 侧再用 `NOT NULL + UNIQUE` 兜底。

### `category` 分类表

| 字段 | 类型 | 说明 |
|---|---|---|
| id | int | 主键 |
| category_name | varchar(20) | 分类名 |
| category_alias | varchar(30) | 分类别名 |
| create_user / last_update_user | int | 创建人 / 最后更新人 |
| create_time / update_time | datetime | 时间戳 |

> 索引：`category_name` 唯一（`uk_category_name`）；`create_user`、`last_update_user` 为外键索引。

### `article` 文章表

| 字段 | 类型 | 说明 |
|---|---|---|
| id | int | 主键 |
| title | varchar(30) | 标题 |
| content_base | varchar(50) | 正文对象名前缀（不含版本与 `.json`）；对象名 = `{content_base}_v{n}.json` |
| content_start_version | int | 版本窗口最旧版本；0 = 未版本化 |
| content_version | int | 已发布版本指针；0 = 从未发布 |
| content_draft_version | int | 草稿槽版本；非空时正文读该版本，发布后清空、不占历史 |
| cover_img | varchar(128) | 封面文件名 |
| state | int | 0 草稿 / 1 发布 / 2 待审 / 3 驳回 |
| reject_reason | varchar(200) | 驳回理由（仅 `state=3` 有效；通过发布或作者重新提交后清空，展示给作者） |
| version | bigint | 乐观锁版本号：保存 / 审核每次 +1，浏览量不参与 |
| category_id | int | 分类外键 |
| create_user | int | 创建人外键 |
| create_time / update_time | datetime | 时间戳 |
| views | bigint | 浏览量 |

> 索引：`(create_user, title)` 唯一（`uk_user_title`）—— 标题**同一作者内唯一**，不同作者可同名。

### `comments` 评论表

| 字段 | 类型 | 说明 |
|---|---|---|
| id | int | 主键 |
| article_id | int | 文章外键（级联删除） |
| content | varchar(200) | 评论内容 |
| user_id | int | 用户外键（级联删除） |
| user_pic | varchar(128) | 用户头像 |
| create_time | datetime | 时间戳 |

### `notification` 站内信表

| 字段 | 类型 | 说明 |
|---|---|---|
| id | int | 主键 |
| title | varchar(120) | 标题 |
| type | varchar(20) | 类型：`system` 系统 / `audit` 审核（头像、作者申请、资料）/ `report` 举报（由 `notify` 的 scene 推导；合并前的 `apply` / `avatar` 会被映射到 `audit`）|
| sender_id | int | 发送方：`-1` 系统消息 / 用户 ID / `NULL` 发送方已注销 |
| receiver_id | int | 接收方：用户 ID / `NULL` 接收方已注销 |
| content | text | 正文 |
| create_time | datetime | 发送时间 |
| is_read | tinyint(1) | 0 未读 / 1 已读 |

> 索引：`(receiver_id, is_read, create_time)` 服务分页与未读数统计；单独的 `create_time` 索引服务每日清理任务。

### `author_apply` 作者申请表

| 字段 | 类型 | 说明 |
|---|---|---|
| id | int | 主键 |
| user_id | int | 申请人 |
| reason | varchar(500) | 申请理由 |
| status | tinyint | 0 待审 / 1 通过 / 2 拒绝 |
| reject_reason | varchar(255) | 拒绝原因 |
| review_user | int | 审批人 |
| review_time | datetime | 审批时间 |
| create_time | datetime | 提交时间 |
| pending_flag | tinyint | **生成列**：`IF(status = 0, 1, NULL)`，仅为承载唯一约束 |

> 索引：`(user_id, pending_flag)` 唯一（`uk_pending`）—— 保证「每个用户最多一条待审」；`NULL` 不参与唯一性，所以已通过/已拒绝的历史记录不受影响。另有 `(status, create_time)` 与 `user_id` 两个普通索引。

### `avatar_apply` 头像审核记录表

| 字段 | 类型 | 说明 |
|---|---|---|
| id | int | 主键 |
| user_id | int | 申请人 |
| pending_pic | varchar(128) | 待审头像对象名（存 avatar 桶）|
| status | tinyint | 0 待审 / 1 通过 / 2 拒绝 |
| reject_reason | varchar(200) | 拒绝理由 |
| review_user | int | 审核人 |
| review_time | datetime | 审核时间 |
| create_time | datetime | 提交时间（审核列表展示用）|
| pending_flag | tinyint | **生成列**：`IF(status = 0, 1, NULL)`，仅为承载唯一约束 |

> 索引：`(user_id, pending_flag)` 唯一（`uk_pending`），与 `author_apply` 同款，保证「每个用户最多一条待审」。

### `profile_apply` 昵称/个签审核记录表

和 `avatar_apply` 同款（`status` 0/1/2 + `reject_reason` + `review_user/time` + 生成列 `pending_flag`），两处不同：

- `type`：1 昵称 / 2 个签——昵称与个签可以**各自**有一条待审，所以唯一索引是 `uk_pending(user_id, type, pending_flag)`；
- `pending_value`：待审的文本（代替头像那张表的 `pending_pic` 对象名）。

**待审期间不锁人**：`user.nickname` 仍是旧值，用户始终有名字；审核通过才写回并起 7 天改名锁定期（Redis `profile:nickname:lock:{userId}`）。
> 外键 `fk_avatar_user` 指向 `user.id`，`ON DELETE CASCADE`——用户注销时自动清理，不留悬挂记录。

### `notification_mail` 邮件投递记录表

| 字段 | 类型 | 说明 |
|---|---|---|
| id | bigint | 主键 |
| to_email | varchar(128) | 收件邮箱 |
| subject | varchar(200) | 主题 |
| content | text | 纯文本正文（兜底载体）|
| content_html | mediumtext | HTML 正文；为 `NULL` 时只发纯文本 |
| status | varchar(16) | pending / sending / sent / failed（sending = 已被重试任务领取）|
| retry_count | int | 已重试次数 |
| error | varchar(500) | 失败原因 |
| create_time / sent_time | datetime | 时间戳 |

### `report` 举报表

| 字段 | 类型 | 说明 |
|---|---|---|
| id | int | 主键 |
| reporter_id | int | 举报人 user.id |
| target_type | varchar(16) | `article` 文章 / `comment` 评论 / `user` 用户 |
| target_id | int | 举报对象 id；与 `target_type` 一起确定唯一对象 |
| reason | varchar(200) | 举报理由 |
| status | tinyint | 0 待处理 / 1 已处置 / 2 已驳回 |
| handle_user | int | 处置人 user.id |
| handle_time | datetime | 处置时间 |
| create_time | datetime | 提交时间 |

> 索引：`(reporter_id, target_type, target_id)` 唯一（`uk_reporter_target`）——保证「同一人对同一对象只能举报一次」；
> `(status, create_time)` 服务站长按状态分页；`reporter_id` 外键 `ON DELETE CASCADE`，注销时举报记录一并清理。
>
> `target_id` **没有外键**：它指向三张表之一，外键建不出来。对象被删后记录仍在（列表里显示「（原内容已不存在）」），
> 举报历史不会因为删文章/删评论而凭空消失。

### `article_like` 点赞表 / `article_favorite` 收藏表

两张表结构对称：

| 字段 | 类型 | 说明 |
|---|---|---|
| id | int | 主键，自增 |
| user_id | int | 点赞人 / 收藏人 user.id |
| article_id | int | 文章 article.id |
| create_time | datetime | 点赞 / 收藏时间 |

> 索引：`(user_id, article_id)` 唯一（`uk_like_user_article` / `uk_fav_user_article`），重复操作撞唯一键即幂等成功；
> `article_id` 普通索引服务计数；`user_id` 与 `article_id` 均为外键 `ON DELETE CASCADE`——删文章或注销用户时关联记录自动清理。
>
> 收藏只记引用不存快照：文章改版 / 重新发布后收藏仍在、看到最新已发布版本；撤回 / 待审 / 驳回期间（`state != 1`）
> 我的收藏列表按 `a.state = 1` 过滤隐藏，重新发布后自动恢复。

## 核心接口概览

统一响应格式 `Result`：`{ "code": 0, "message": "...", "data": ... }`（0 成功 / 1 失败）。

### 用户 `/user`

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/user/captcha` | 获取图形验证码（人机校验，发码前使用）|
| POST | `/user/email/code` | 发送邮箱验证码（`scene=register\|reset`，需带 `captchaId`/`captchaCode`）|
| POST | `/user/register` | 注册（校验邮箱验证码 + 邮箱唯一）|
| POST | `/user/login` | 登录（失败 3 次后需携带图形验证码；10 次锁定 5 分钟）|
| GET | `/user/loginCheck` | 登录态校验 |
| GET | `/user/writerInfo` | 作者信息（公开）；按昵称查头像、签名、发文数等 |
| GET | `/user/masterInfo` | 站长信息（公开） |
| GET | `/user/userInfo` | 获取个人信息 |
| GET | `/user/favorites` | 我的收藏分页（需登录，所有角色共用）；按收藏时间倒序，`search / searchType`（0 标题 / 1 作者）可选，只返回已发布文章，每条带 `favoriteTime / likeCount / favoriteCount`（不返回 `liked / favorited`） |
| GET | `/user/nowLogo` | **只**取当前生效头像三个字段（`userPic` / `userPicSrc` / `userPicThumbSrc`），比 `userInfo` 轻；头像页提交/重置后、以及前端应用启动时回写 store 用它 |
| PATCH | `/user/update` | 更新信息 |
| PATCH | `/user/updateUserLogo` | 提交待审头像（进 avatar 桶并建待审记录，**不**直接改 `user_pic`；站长审批通过后才生效）|
| PATCH | `/user/updatePass` | 修改密码 |
| PATCH | `/user/update` | 修改昵称 / 个签 / 邮箱；昵称与个签走内容规则（格式类直接拒、内容类落待审、成功起 7 天锁定期）；**个签仅作者与站长**。响应：`code=0` + `data.status`（`UPDATED` 已生效 / `PENDING` 邮箱已生效、昵称或个签进了审核队列，`data.message` 给提示语）；格式错、锁定期内、Token 不匹配仍是 `code=1` |
| GET | `/profile/manage/list` | 昵称 / 个签审核列表（站长）|
| PATCH | `/profile/manage/review/{id}` | 审批昵称 / 个签（站长；通过写回并起锁定期，拒绝需给理由）|
| POST | `/user/forgetPass` | 忘记密码 |
| GET | `/user/logout` | 登出 |
| GET | `/user/accountManage` | 账号分页（站长） |
| PATCH | `/user/changeType` | 变更身份（站长） |
| DELETE | `/user/delete` | 删除账号（站长） |
| DELETE | `/user/removeUserLogo` | 移除头像（**有待审头像时拒绝**：重置清的是当前生效的头像，待审记录还在队列里，审批通过后又会把它设回去）|

### 文章 `/article`

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/article/list` | 我的文章分页；可带 `timeOrder`（1 发布时间升序 / -1 降序，不带为默认「最后改动」倒序） |
| POST | `/article/add` | 新增文章（`multipart/form-data`：`article` JSON 部分 + 可选 `cover` 文件）|
| PATCH | `/article/update/{id}` | 更新文章（同上；不传 `cover` 且 `coverImg` 为空串表示删除封面）|
| DELETE | `/article/delete` | 删除文章 |
| GET | `/article/count` | 文章统计 |
| GET | `/article/manageArticles` | 全站文章分页（站长）；同样支持 `timeOrder`，显式排序时不再把命中违禁词的待审稿排前面 |
| PATCH | `/article/assess` | 审核文章（站长）：`state=1` 通过 / `state=3` 驳回，驳回必须带 `rejectReason`；可带 `version`（审阅行的版本，不带则用入口读数） |
| GET | `/article/history/{id}` | 时光机：本人文章的已发布版本列表（`contentVersion / title / savedAt / current`） |
| GET | `/article/history/{id}/{v}` | 时光机：取某一版正文（只读） |
| GET | `/article/public/list` | 公开文章分页（分类/搜索/作者）；带关键词时混合召回，agent 不可用则标题匹配，响应 `mode` 标明 |
| GET | `/article/public/{id}` | 公开文章详情（附带 `likeCount / favoriteCount / liked / favorited`，未登录 `liked / favorited` 固定 `false`）|
| GET | `/article/public/hot` | 热门文章 Top10 |
| PATCH | `/article/public/{articleId}/views` | 增加浏览量 |
| GET | `/article/{articleId}/comments` | 评论分页（公开） |
| POST | `/article/{articleId}/comments` | 发表评论（需登录，含敏感词与长度校验；`articleId` 以路径为准） |
| DELETE | `/article/comments/{commentId}?articleId=` | 删除评论（站长 / 文章作者 / 评论本人） |
| PUT | `/article/{articleId}/like` | 点赞（幂等，需登录）；返回 `liked / likeCount` |
| DELETE | `/article/{articleId}/like` | 取消点赞（幂等，需登录）；返回 `liked / likeCount` |
| PUT | `/article/{articleId}/favorite` | 收藏（幂等，需登录）；返回 `favorited / favoriteCount` |
| DELETE | `/article/{articleId}/favorite` | 取消收藏（幂等，需登录）；返回 `favorited / favoriteCount` |

> 时光机两个接口**只认作者本人**（`create_user == 当前用户`），站长看别人的文章同样 403；**只读**，没有恢复/写入接口。
>
> 公开阅读与互动：`/article/public/**`、评论列表与 `/user/writerInfo`、`/user/masterInfo` 标 `@AllowAnonymous`；评论发布 / 删除与点赞 / 收藏默认需要登录（未登录 401）。公开接口**不回 `username`（登录名）**——昵称 / 个签 / 头像 / 邮箱（联系用）够公开页用了，
> 登录名与密码是一对，公开等于把爆破目标送出去。`email` 是有意保留的联系方式。

### 分类 `/category`

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/category/add` | 新增分类 |
| GET | `/category` | 分类列表 |
| PATCH | `/category/update/{id}` | 更新分类 |
| DELETE | `/category/delete/{id}` | 删除分类 |

### 作者申请 `/applyAuthor`

**按使用者分两段路径**：用户侧挂在 `/applyAuthor` 下，站长侧统一走 `/applyAuthor/manage/**`。
分开的目的是让 URL 一眼能看出是站长侧，并在方法上标 `@RequireRole(CurrentUser.ROLE_MASTER)`；
此前两种接口共用 `/apply/author/*` 前缀，分不出差别，加接口时容易漏权限。

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/applyAuthor` | 提交作者申请（body 可选 `reason`）|
| GET | `/applyAuthor/mine` | 我的最新申请状态 |
| GET | `/applyAuthor/manage/list` | 申请列表（站长）|
| PATCH | `/applyAuthor/manage/review/{id}` | 审批（站长）：`pass=true/false` |

> 审批通过会把申请人提升为作者（type=1）并失效其登录态；提交与结果均通过站内信/邮件通知。
> 拒绝理由最长 200 字，与头像 / 资料 / 举报理由及文章驳回理由共用 `constant/ReasonLimits.MAX_REASON_LENGTH`。
>
> `/manage/**` 下的接口同时受两道保护：方法上的 `@RequireRole(CurrentUser.ROLE_MASTER)`，以及 Controller 内的 `CurrentUser.requireMaster()`。
> 后者是纵深防御——注解万一漏标，默认登录也挡住匿名，角色判断仍在。

### 头像审核 `/avatar`

**提交入口不在这个前缀下**——「上传自己的头像」是用户侧动作，仍走 `PATCH /user/updateUserLogo`；
这里只有「查自己的待审状态」与站长侧审核，同样按 `/manage/**` 分段。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/avatar/mine` | 我的最新一条提交记录（无则 `data` 为 null）|
| GET | `/avatar/manage/list` | 审核列表（站长）；可选 `status` 筛选 |
| PATCH | `/avatar/manage/review/{id}` | 审批（站长）：`pass=true/false`，拒绝必须给 `rejectReason` |

> 审批通过时先把待审对象从 avatar 桶**复制**到 pic 桶，再写 `user_pic`。
> `user_pic` 的读取侧（预签名、重置、缩略图补齐）一律按 pic 桶解析，而对象名里没有桶信息——
> 不搬就会指向一个 pic 桶里不存在的对象，表现为头像裂图。搬不动则把记录退回待审，站长可重试。
>
> `/manage/**` 同样受 `@RequireRole(CurrentUser.ROLE_MASTER)` 与 `CurrentUser.requireMaster()` 两道保护。
>
> 通知场景：提交 → 站长（`avatar-submitted: both`）；通过 → 申请人（`avatar-approved: inbox`，轻量告知不发邮件）；
> 拒绝 → 申请人（`avatar-rejected: both`，邮件走 `avatar-rejected` 模板把理由送到）。

### 举报 `/report`

用户对**文章 / 评论 / 用户**三种对象发起举报；`target_type` 与 `target_id` 一起确定唯一对象
（三张表的 id 各自自增，单看 id 分不清指的是哪张表）。站长侧同样按 `/manage/**` 分段，
受 `@RequireRole(CurrentUser.ROLE_MASTER)` 与 `CurrentUser.requireMaster()` 两道保护。

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/report` | 提交举报（登录即可）。举报人取自登录态，不接受前端传入 |
| `GET` | `/report/manage/list` | 举报列表（站长），可按 `status` 筛（0 待处理 / 1 已处置 / 2 已驳回）|
| `PATCH` | `/report/manage/handle/{id}` | 处置（站长）：`handled=true` 认定违规，`false` 驳回举报 |

**举报只记不改内容**：删评论仍走 `DELETE /article/comments/{commentId}`，下架文章仍走 `/article/assess`，
站长在举报列表里点的就是这批既有的按钮。处置逻辑只有一份，也不会出现「举报中心删不掉、别处能删」这类不一致；
代价是「认定违规」与「处理内容」是两步——**处置标记不会自动删除内容**，页面文案也照实这么写。

提交时会挡三种情况：**对象不存在**（含已被删）、**举报自己**、**重复举报**（并发下由唯一索引兜底）。
列表每条都带举报人、被举报对象的摘要；评论类举报另带 `targetParentId`（所属文章 id）——
评论没有独立页面，站长要么跳去文章下看，要么用删评论接口，而那个接口要求 articleId。

> 通知场景：提交 → 站长（`report-submitted: both`）；处置 → 举报人（`report-handled: inbox`）
> 与被处置方（`report-notice: inbox`）；驳回 → 举报人（`report-rejected: inbox`）。
> 站内信独立归入 `report` 类型，铃铛里可按「举报」筛选。

### 审核中心 `/review`

五种待办（文章 / 头像 / 作者申请 / 资料审核 / 举报）的聚合计数，给前端菜单角标与审核中心页用。
资料审核这一类命中内容规则的昵称才会进（见「审核中心 · 资料审核」与 `profile_apply` 表），计数键为 `profile`。

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/review/summary` | 五类待办数（站长）。返回固定五个键：`article` / `avatar` / `authorApply` / `report` / `profile`；非站长返回「权限不足」|

**只做汇总，不做任何状态变更**：列表与处置仍走各自原有的接口（`/article/manageArticles` + `/article/assess`、
`/avatar/manage/**`、`/applyAuthor/manage/**`、`/report/manage/**`）。各类型的数据模型天然不同，
不新建统一审核表——前端 `ReviewCenter.vue` 只负责把五个面板收在一处。

> 权限两层：`/review/summary` 标 `@RequireRole(CurrentUser.ROLE_MASTER)`（作者、读者均 403），
> Controller 里另有 `CurrentUser.requireMaster()` 兜底。

### 站内通知 `/notification`

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/notification/list` | 我的站内信分页（倒序）；可选 `type` 筛选（`system` / `apply`，不传或 `all` 查全部）|
| GET | `/notification/unreadCount` | 未读数 + 会话剩余秒数：`{count, expiresIn}`；铃铛轮询兼作到期检查（见「登录到期提醒」） |
| PATCH | `/notification/read/{id}` | 标记单条已读 |
| PATCH | `/notification/readAll` | 全部标记已读 |
| DELETE | `/notification/{id}` | 删除单条（仅限本人）|

> 接收方一律取登录态，不接受前端传 `userId`，避免越权读取他人消息；删除同样以「id + receiver_id」双条件限定，删不到别人的。

### 检索问答 `/agent`

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/agent/ask` | 检索 + LLM 问答（SSE 流式，转发 agent；流中含 `session` 事件回传会话 ID） |
| GET | `/agent/sessions` | 列出当前用户的会话列表 |
| GET | `/agent/sessions/{id}/messages` | 获取会话历史消息 |
| DELETE | `/agent/sessions/{id}` | 删除会话 |
| GET | `/agent/health` | 健康与入库统计；`enabled` 是 Java 总开关，`ok` 是 agent 上报的 LLM 可用性 |

> **问答与搜索是两条能力线**：站内搜索只需要召回，不依赖生成模型；agent 只跑召回时（未配 LLM 或端点不可达），`/agent/health` 返回 `ok=false`，前端据此隐藏问答入口，`/ask` 与会话接口回「AI 助手未启用」且不创建会话，搜索与入库照常。搜索没有独立接口，走 `/article/public/list`（见「站内搜索与降级」）。

## 部署

### 基础环境

| 组件 | 版本/说明 |
|---|---|
| Java | 21 |
| MySQL | 8.0 |
| Redis | 6+ |
| RustFS | S3 兼容对象存储 |
| article_trace_agent | 可选，未启动时问答接口返回失败但不影响主业务 |

### 启动步骤

1. 初始化数据库：`source article_trace.sql`。
2. 配置 RustFS：启动后访问 `IP:9001` 创建 `pic`、`content`、`avatar` 三个私密桶（后端不会自动建桶；缺 avatar 桶时提交头像会失败）。
3. 配置：复制 `application_templete.yml` 为 `application.yml`，填写 `${}` 占位符（数据库、Redis、JWT 密钥、RustFS 凭据、默认管理员、agent 地址等）。`application.yml` 已被 `.gitignore` 忽略，不会提交到仓库。
4. 启动（`mvn compile` 会自动生成 gRPC stub 到 `com.articleTraceBack.rpc.gen` 包）：

```bash
mvn spring-boot:run
# 或打包后运行
mvn clean package && java -jar target/article_trace-*.jar
```

> **从旧版本升级（正文时光机）**：`article` 表的 `content` 列已改名 `content_base`，并新增 `content_start_version` / `content_version` / `content_draft_version`。
> 存量库必须先跑迁移脚本，否则已发布文章会读不到正文：
>
> ```bash
> python scripts/migrate_article_versions.py      # 复制正文对象为 _v1.json + 改列 + 回填版本
> ```
>
> 脚本幂等：整库还没迁移时做全量迁移；已经迁移过、只是缺 `content_draft_version` 列时做增量补列并回填。
> 迁移前会把 `article` 整表备份成 `article_bak_yyyyMMdd_HHmmss`。
>
> **从旧版本升级（读者互动表）**：`article_like` / `article_favorite` 是后加的两张表，存量库必须先执行增量 DDL
> （可重复执行），再发布后端；否则文章详情会因查不到互动表直接 500：
>
> ```bash
> mysql -u<用户> -p <库名> < scripts/migrate_article_interactions.sql
> ```

### 上公网时的两个额外配置

- **`S3.endpoint`**：它会被写进图片的预签名 URL，**必须填浏览器能访问到的地址**。
  默认的 `http://127.0.0.1:9000` 只在浏览器与后端同机时可用；部署到服务器后要改成对象的对外地址
  （如 `https://files.example.com`），再用反向代理接回 RustFS 的 9000。
  建议用**独立子域**而不是主域下的路径前缀——S3 签名把 Host 和路径都算进去了，路径被改写会验签失败。
- **`S3.internalEndpoint`**（环境变量 `RUSTFS_INTERNAL_ENDPOINT`，可选）：**服务端自己读写对象**的地址，留空则与 `S3.endpoint` 同值。
  上公网后建议填内网地址（compose 部署填 `http://rustfs:9000`，后端裸机跑填 `http://127.0.0.1:9000`）——
  不填的话，服务端读正文会拿对外域名绕公网一圈（hairpin），站点在海外时详情页的延迟几乎全压在这一跳上。
- **`JWT.cookieSecure`**（环境变量 `JWT_COOKIE_SECURE`）：站点上了 HTTPS 后置 `true`。
  反之（置 `true` 却没有 HTTPS）浏览器会拒绝保存登录 Cookie，表现是「登录成功但一刷新就退出」，
  而且没有任何报错提示。

### 敏感词库（外部优先）

- **模板词库（仓库里提交的就是它）**：`article_trace_back/res/sensitive_words_templete.txt`，一行一词。它**只是模板**：部署（或重置词库）时**手动 mv / cp 成运行期文件名** `sensitive_words.txt`。
  `docker-compose.yml` 已把它挂到容器 `/app/res`，正好是配置项 `sensitive_word.filePath`
- **运行期以部署现场那份为准**：容器里是 `/app/res/sensitive_words.txt`（compose 挂载 `./res` 而来，部署时由模板 mv 成），手机站是 `/opt/article-trace/res/sensitive_words.txt`。现场可直接改、30 分钟热更新；**运行期与模板不一致属正常**，别用「与仓库 md5 相同」去卡它；但要**定期核对词条规模**，外部文件被写空或截断会**静默削弱过滤能力**。
  （`./res/sensitive_words.txt`，容器工作目录是 `/app`）指向的路径。
  **改这个文件即可生效**：默认 30 分钟内热更新，不用重启、不用重建镜像。
- **内置词库（兜底）**：`src/main/resources/sensitive_words.txt`，打包进 jar。
  外部文件不存在或读取失败时用它；本次重载失败会保留原有词表并在下一轮重试，
  不会让违规词校验凭空失效。
- ⚠️ **两份内容务必同步**：外部文件只要存在就被优先采用，所以**放一个空的 / 占位的 / 过期的
  外部文件，会静默把过滤能力削弱甚至清空**——历史上 `res/sensitive_words.txt` 就只是个写着
  `666` / `999` 的占位文件。改词库时改外部那份，并且同步内置那份。
- **匹配语义：Aho-Corasick 纯子串、大小写敏感、没有词边界**，所以过短的词条很容易误伤：
  例如裸词 `代开` 会命中「迭**代开**发」。
  加词时优先用长词 / 组合词，避免 2 字高频词。

热更新的实现方式：`SensitiveWordHolder` 持有一个可替换的匹配器引用，业务每次匹配时现取；
定时任务检测到文件变更后构建新实例并整体替换引用，因此变更**立即对业务生效**。

## 测试

### 环境准备（首次跑测试前必须做一次）

测试**不会**碰开发库：它连的是独立的 `article_trace_test` 和 Redis 的 DB 14/15，
配置在 `src/test/resources/application.yml`。这份配置会覆盖主配置（Spring Boot 按文件名整体替换），
其中已关闭邮件投递与各类后台任务，所以跑测试不会真发邮件、也不会被定时任务打扰。

初始化测试库（**可重复执行**，每次先清空再重建）：

```bash
python scripts/init_test_db.py
```

新库建表以仓库根目录的 `article_trace.sql` 为唯一来源；存量库升级用 `scripts/` 下的迁移脚本（`migrate_article_versions.py`、`migrate_article_interactions.sql` 等），不是第二份建库脚本。
数据库连接可用环境变量覆盖，便于 CI：`TEST_DB_HOST` / `TEST_DB_PORT` / `TEST_DB_USER` / `TEST_DB_PASSWORD` / `TEST_DB_NAME`。

> ⚠️ **本地跑测试要先传口令**：测试配置里的 MySQL / Redis 口令默认是 **占位符**（`test-only-db-pw` 等），
> 特意写成与开发库不同——clone 后不配就连不上，避免误连开发库。本地执行前先设：
> `$env:TEST_DB_PASSWORD=<本地 MySQL 口令>` 与 `$env:REDIS_PASSWORD=<本地 Redis 口令>`（或对应系统环境变量），
> 否则会报 `Access denied for user 'root'@'localhost'`。

> **注意**：本项目的配置有**四份**，新增配置项时要逐个同步，漏一处就会出现「一边能用、另一边静默用默认值」：
>
> | 文件 | 用途 |
> |---|---|
> | `src/main/resources/application.yml` | 本地开发（gitignore，各人自建） |
> | `src/main/resources/application_templete.yml` | 对外模板，随仓库发布 |
> | `docker/backend/application-container.yml` | 容器内配置，compose 挂载为 `/app/config/application.yml` |
> | `src/test/resources/application.yml` | 测试专用（独立库 + Redis DB 14/15） |
>
> 测试那份改了主配置不会自动跟随，否则测试会用默认值静默跑过。

### 单元 / 集成测试清单

除 Ask 集成测试与 `AgentSessionServiceTest` 需要 agent 外（未启动时用 `assumeTrue` 自动跳过，不会导致构建失败），其余测试都不需要：

| 测试类 | 覆盖点 |
|---|---|
| `ArticleStateMachineTest` | 文章状态转移表（11 条合法 / 7 条非法）+ `updateState` 集成行为 |
| `ArticleEditAndCacheSafetyTest` | 编辑撞名不丢正文（旧文件删除在写库之后）；热门文章缓存损坏不导致 500 |
| `SensitiveWordReloadTest` | 敏感词热更新对业务立即生效；空词表与缺失文件不影响匹配能力 |
| `CoverAndLogoConsistencyTest` | 封面随文章提交：服务端生成 key、空串删除、失败回收；图片须 MIME 与扩展名同时通过 |
| `BoundaryAndExceptionTest` | 异常兜底不泄露内部细节、格式异常保留真因、分页参数归一化、缺分类不 NPE |
| `ViewSyncReliabilityTest` | 浏览量同步：残留不被覆盖、无新数据时也消费、失败保留待重放 |
| `ArticleTitleConflictGuardTest` | 串行重名在 Controller 层被拦截，不触碰正文文件 |
| `AuthorApplyConcurrencyTest` | 并发审批只有一方成功；并发提交只留一条待审 |
| `EmailCodeServiceTest` | 验证码发送 / 冷却 / 一次性消费；并发消费只成功一次；**输错 5 次后作废 + 锁定，此时拿正确的码也进不去**，且锁定期间不允许重发 |
| `UserDeleteCascadeTest` | 注销用户时其作者申请被一并清理 |
| `AuthorApplyServiceTest` | 作者申请提交 / 审批 / 拒绝主流程 |
| `AvatarApplyServiceTest` | 头像提交 / 审批主流程：待审期间 `user_pic` 不变、通过时先搬进 pic 桶、拒绝只丢待审对象、转正失败回退待审；各环节的通知也一并断言（`RustFsUtil` 已 mock）|
| `ReportServiceTest` | 举报提交 / 处置主流程：举报自己、重复举报、对象不存在、理由不合法一律拒绝且不留记录；处置走条件更新只能成功一次；**断言内容不被本服务动过**（删评论仍归原接口），并核到双方的通知 |
| `AvatarApplyConcurrencyTest` | 并发提交只落一条待审；并发审批只有一个成功，且 `user_pic` 与最终状态一致 |
| `ReviewRemindTaskTest` | 五类待审（文章/头像/作者申请/资料/举报）的定时邮件提醒 |
| `ReaderInteractionMapperTest` | 点赞 / 收藏唯一索引幂等、删文章或删用户级联清理、批量计数 |
| `ReaderInteractionControllerTest` | 点赞 / 收藏幂等与并发只落一条、未发布一律「文章不存在」、我的收藏过滤草稿 / 标题与作者搜索 / 撤回隐藏与重发恢复、详情补计数、未登录拒绝 |
| `AgentSessionServiceTest` | agent 会话索引与清理（**需 agent 已启动**）|
| `NotificationServiceTest` · `NotificationControllerTest` · `NotificationCleanupTest` | 站内信投递、接口、清理 |
| `AgentDisabledTest` | agent 关闭时主业务降级 |
| `EmailTemplateUtilTest` | 邮件模板渲染：双载体、占位符替换与缺值保留 |
| `NotificationMailTemplateTest` | 带模板的通知：HTML 载体转义、纯文本载体原样、模板缺失退回纯文本、avatar 类型归类 |
| `EmailUtilTest` · `MailServiceTest` | 发信链路与邮件投递重试（需 `-Dmail.to=` 才真发）|
| `PasswordChangeCasTest` | 两人同时改密：条件更新保证只有一个生效 |
| `TextNormalizerTest` | 违禁词匹配前的归一化（插空格 / 全角 / 零宽字符的绕过写法）|
| `CaptchaRateLimitTest` | 拉图限流：计数键必带过期（INCR 与 EXPIRE 同在一个 Lua）|
| `ProfileGuardTest` | 昵称/个签规则：格式类直接拒、内容类进待审，含插空格/全角/emoji 的绕写 |
| `ProfileNicknameUpdateTest` | 昵称修改链路：正常改名立即生效 + 7 天锁定期；内容命中落待审且保留旧值；格式类不进队列 |
| `ProfileApplyReviewTest` | 昵称审核：通过写回并起锁定期、拒绝只记理由、重复处理被 CAS 挡住 |
| `ArticleSensitiveFlagTest` | 审核通过（2→1）后清掉「命中违禁词」标记，命中词仍保留 |
| `ArticleSensitivityGuardTest` | 违禁词判定规则：草稿不扫，送审 / 发布命中一律转待审；打标每次重算、去重拼接、超长截断 |
| `ArticlePublishPolicyTest` | 发布意图 + 角色 → 目标状态：草稿人人可存，提交时站长发布、作者送审，非法取值被拒 |

测试数据由 `TestFixtures` 现场创建（用户名带 `zz-test-` 前缀便于识别），
用例不依赖库里已有的数据——此前的写法会从开发库捞一条现成记录，在干净的测试库上必然失败。

```bash
mvn test
```

### Ask 集成测试

[ArticleAgentAskTest](src/test/java/com/articleTraceBack/ArticleAgentAskTest.java) 模拟用户输入问题，调用 agent 的 `Ask` 接口，验证返回 LLM 答案。

**运行前提**：`article_trace_agent` 的 gRPC server 已启动（agent 未启动时测试会通过 `assumeTrue` 自动跳过，不会导致构建失败）：

```bash
cd ../article_trace_agent && .venv/Scripts/python -m server.server
```

运行测试（默认问题「什么是 gRPC？」）：

```bash
mvn test -Dtest=ArticleAgentAskTest
```

自定义问题（`-Dask.query` 模拟用户输入）：

```bash
mvn test -Dtest=ArticleAgentAskTest -Dask.query="你的问题"
```

## 开发注意事项

### IDE 中 gRPC 生成类报红

`com.articleTraceBack.rpc.gen` 包下的类（`ArticleAgentServiceGrpc`、`Article` 等）由 protobuf 插件在**编译期生成**，位于 `target/generated-sources/protobuf/`。IntelliJ 若报「无法解析符号」，按以下顺序处理：

1. 先执行一次 `mvn compile` 生成代码；
2. 点击 **Reload Maven Project**（pom 已配置 `build-helper-maven-plugin` 显式声明生成目录为 source root）；
3. 若仍报红，手动将 `target/generated-sources/protobuf/java` 与 `target/generated-sources/protobuf/grpc-java` 标记为 **Generated Sources Root**。

