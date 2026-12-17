<div align="center">
<img width="150" height="60" alt="logo2" src="https://github.com/user-attachments/assets/b70382ca-0577-49c3-b568-50e256632efc" />
</div>
# 文迹 · Article Trace

一个基于 **Spring Boot 3 + Vue 3** 的前后端分离式 Web 文章平台，另附独立的 **Python RAG 检索问答微服务**

## 项目简介

**文迹（Article Trace）** 面向 **读者、作者、站长** 三类用户，涵盖文章分类、撰写发布、审核、阅览、评论、账号与通知体系，并接入独立的 AI 检索问答服务。

### 用户角色

| 角色  | type | 权限说明                                                   |
| --- | ---- | ------------------------------------------------------ |
| 站长  | `0`  | 全站文章审核、作者申请审批、头像审核、举报处理（四项收在「审核中心」一页）、用户身份管理、删除任意文章/评论 |
| 作者  | `1`  | 撰写、编辑、删除自己的文章，管理自己的分类                                  |
| 读者  | `2`  | 浏览文章、发表评论、点赞 / 收藏、管理个人信息                              |

> 注册一律为**读者**；想要发文需在**申请成为作者**页提交申请，由站长审批通过后自动提权，并强制重新登录以刷新身份。

## 功能特性

**账号与安全**

- **注册 / 找回密码**：均走**邮箱验证码**，注册时校验邮箱唯一。注册会自动生成一个初始昵称。
- **人机校验（图形验证码）**：获取邮箱验证码前需通过图形验证码。
- **登录防爆破**：按**IP + User-Agent**指纹计数，失败计数限流，计数 15 分钟固定窗口，登录成功立即清零。
- **鉴权**：JWT + Redis 双校验，BCrypt 加密。 **HttpOnly Cookie** 下发JWT，配合 `SameSite=Lax` 防 CSRF。

**内容体系**

- **文章**：富文本撰写、封面上传（选图后按 3:2 客户端裁剪）、正文插图（选图 / 粘贴 / 拖入后支持自由裁剪）；作者可**存草稿**或**送审**，站长审核通过才置为已发布（驳回可修改后重投）。标题在同一作者内唯一。
- **正文时光机**：每次审核通过留下一版正文（最多保留 10 版），作者可在文章列表打开「历史」**只读**浏览发布过的版。
- **公式与 Markdown**：正文支持 LaTeX 公式（KaTeX **客户端**渲染，渲染结果不进存储）与 Markdown 导入（粘贴即转正文）；字号 6 档。存储仍是 HTML，后端与清洗白名单未改。列表摘要会先剔掉公式段，免得卡片上出现 `$x^2$` 原文。
- **富文本清洗**：正文在**落库与回显两头**都做 jsoup 白名单清洗（保留 `p` / `img` 等排版标签，剥掉脚本、事件属性与 `javascript:` 伪协议），防止存储型 XSS。编辑器插入的图片是 base64 内联的 `data:`，这部分**保留位图**（png / jpeg / gif / webp / bmp）——但 `data:image/svg+xml` 一类一律剔除，SVG 能内嵌脚本，而正文是 `v-html` 直渲染。
- **分类**：作者自定义分类，读者按分类浏览。
- **评论**：登录评论 + 敏感词校验 + 分级删除。
- **点赞与收藏**：登录后可对已发布文章点赞 / 收藏，随时取消（幂等，详情页展示全站计数）；个人中心「我的收藏」按收藏时间倒序分页，支持按标题 / 作者搜索与就地取消。收藏只记引用不存快照：文章撤回 / 待审期间从列表隐藏，重新发布后自动恢复；文章删除时级联清理。
- **敏感词过滤**：Aho-Corasick 多模式匹配，外部词库 30 分钟热更新。文章命中落入待审并优先审核。
- **举报**：登录用户可举报**文章 / 评论 / 用户**，站长在**举报处理**页处置。
- **浏览量统计**：Redis 缓冲累加 + 定时同步 MySQL + 热门 Top10 缓存。
- **对象存储**：图片与内容 JSON 分桶存于 RustFS（S3 兼容），列表页走缩略图。

**通知与运营**

- **站内信 + 邮件**：统一的 `NotificationService` 门面，按场景配置渠道（站内 / 邮件 / 两者）。邮件**先落库再异步投递**，失败自动重试（上限 2 次）；站内信 30 天自动清理。
- **登录到期提醒**：铃铛轮询时顺带检查会话剩余时长，剩余 6 小时 / 1 小时各发一条站内信；过期后跳登录页并带 `redirect` 回原页面，编辑中的稿子会先落本地浏览器草稿。
- **作者申请**：读者提交 → 通知站长 → 审批提权 → 通知申请人；每 12 小时检查一次站内待审请求并发送邮件提醒站长。
- **AI 检索问答**：独立的 Python RAG 微服务（gRPC），支持文章索引增量/全量同步、条目对账与多轮会话；Java 侧有总开关，关闭时整体降级、不影响主服务。生成模型可以只部署在别的机器上，**不部署生成模型时只保留召回**。
- **站内搜索**：复用公开列表 `GET /article/public/list`，带关键词时优先走 agent 的混合召回搜索（BM25 + 向量 + RRF，只召回不生成），agent 关闭或超时时自动降级为标题匹配，无关键词时不影响原列表行为。

**界面与体验**

- **明暗主题**：亮色「宣纸竹青」/ 暗色「沉香金珀」两套令牌，门户、文章详情与后台顶栏都可切换，选择持久化到本地；暗色下正文插图自动压暗防眩光（悬停恢复原画）、Logo 反色。Element Plus 的暗色变量一并映射，未单独定制的组件自动跟随。

## 技术栈

- **后端**：Spring Boot 3.5 · Java 21 · MyBatis-Plus · MySQL 8 · Redis · RustFS(S3) · JWT · BCrypt · Spring Mail · easy-captcha · jsoup · gRPC / Protobuf
- **前端**：Vue 3.5 · Vite 7 · Element Plus · Pinia · Vue Router · Axios · TipTap（富文本）· KaTeX（公式）· Sass
- **AI 服务**：Python · gRPC · 双路召回（dense + sparse）+ RRF 融合 · LLM 生成
- **部署**：Docker Compose（后端 + 前端 Nginx + agent）

## 项目结构

```
article_trace/
├── article_trace_back/          # Spring Boot 后端           → 详见 article_trace_back/README.md
├── article_trace_front/         # Vue 3 前端                → 详见 article_trace_front/README.md
├── article_trace_agent/         # RAG 检索问答微服务（Python）→ 详见 article_trace_agent/README.md
├── scripts/                     # 辅助脚本（init_test_db.py 初始化测试库）
├── docker/                      # 各服务的容器化配置
├── docker-compose.yml           # 一键编排
├── article_trace.sql            # MySQL 建库脚本（12 张表，纯 schema）
├── .env.example                 # 部署环境变量模板
├── README.md                    # 本文件（项目总览）
└── LICENSE
```

> 各子项目的技术细节、目录结构、模块实现、部署方式均在各子目录的 `README.md` 中，本文件只做总览。

## 平台架构

```mermaid
flowchart LR
    subgraph 客户端
        FE[Vue3 前端<br/>Element Plus + Pinia + Axios]
    end
    subgraph 服务端
        Nginx[Nginx<br/>静态资源 + 反向代理]
        BE[Spring Boot 3 后端<br/>Controller → Service → Mapper]
        AGENT[article_trace_agent<br/>Python · gRPC · RAG]
    end
    subgraph 存储层
        MySQL[(MySQL 8)]
        Redis[(Redis)]
        RustFS[(RustFS / S3)]
        SMTP[(SMTP 邮件)]
    end
    FE -->|HTTP/JSON| Nginx
    Nginx -->|/api| BE
    BE -->|gRPC| AGENT
    BE --> MySQL
    BE --> Redis
    BE --> RustFS
    BE --> SMTP
```

## 快速开始

完整的环境准备、配置与启动步骤见各子项目文档：

- 后端：[article_trace_back/README.md](article_trace_back/README.md)
- 前端：[article_trace_front/README.md](article_trace_front/README.md)
- AI 服务：[article_trace_agent/README.md](article_trace_agent/README.md)

简版流程：

```bash
# 1. 初始化数据库（脚本自带 CREATE DATABASE / USE）
mysql -uroot -p < article_trace.sql

# 2. 启动后端
cd article_trace_back
# 将 application_templete.yml 复制为 application.yml，按注释填写（配置支持 ${ENV} 占位）
mvn spring-boot:run

# 3. 启动前端
cd article_trace_front
npm install        # 或 bun install
npm run dev        # Vite 代理 /api → localhost:8080

# 4.（可选）启动 AI 检索问答服务
cd article_trace_agent
# 独立进程，详见该目录 README；Java 侧通过 rpc.agent.enabled 控制是否启用
```

### Docker 部署（云端）

这套编排面向**服务器部署**。本机开发直接用 IDEA + Vite，不需要起容器。

**两层 nginx，职责不同**：宿主机那层终止 TLS 并按域名分流；容器内那层只负责托管静态资源与转发 `/api`。

```
浏览器 ──https://example.com───────► 宿主机 Nginx :443 ──► 127.0.0.1:8080 ──► 前端容器 :80
                                                                                      │ /api
                                                                                      ▼
                                                                                backend :8080
       ──https://files.example.com─► 宿主机 Nginx :443 ──► 127.0.0.1:9000 ──► RustFS
```

**前置**：一个域名，两条 A 记录（主域 + 对象存储子域）；服务器装 `nginx` 与 `certbot`。

#### 1. 宿主机反向代理

写入 `/etc/nginx/conf.d/article-trace.conf`，把 `example.com` 换成你的域名：

```nginx
# 主站 → 前端容器
server {
    listen 443 ssl;
    http2 on;
    server_name example.com;
    ssl_certificate     /etc/letsencrypt/live/example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/example.com/privkey.pem;
    client_max_body_size 11m;              # 必须大于后端的 max-request-size（10MB），否则刚超限的请求会先被这层拦成裸 413（正文 JSON + 封面走同一个 multipart）

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For   $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        # SSE：AI 问答是流式的，不关缓冲打字机效果就没了。逐跳生效，这层也要关
        proxy_buffering off;
        proxy_read_timeout 300s;
        proxy_send_timeout 300s;
    }
}

# 对象存储子域 → RustFS（预签名 URL 是浏览器直接来取的，不经前端）
server {
    listen 443 ssl;
    http2 on;
    server_name files.example.com;
    ssl_certificate     /etc/letsencrypt/live/files.example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/files.example.com/privkey.pem;
    client_max_body_size 3m;

    location / {
        proxy_pass http://127.0.0.1:9000;
        # 必须显式写：nginx 默认传 $proxy_host，而 S3 签名认的是原始 Host
        proxy_set_header Host $http_host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    }
}

# 80 只做跳转，顺带给 certbot 验证
server {
    listen 80;
    server_name example.com files.example.com;
    return 301 https://$host$request_uri;
}
```

再申证书——会自动补全上面的 `ssl_certificate` 并装好续期任务：

```bash
certbot --nginx -d example.com -d files.example.com
```

#### 2. `.env` 必填项

除原有凭据外，上云必须再设这四项：

| 变量                  | 值                               | 不设的后果                                              |
| ------------------- | ------------------------------- | -------------------------------------------------- |
| `RUSTFS_ENDPOINT`   | `https://files.example.com`     | 图片 URL 里是 Docker 内网名 `rustfs`，浏览器解析不了，**全站图片加载失败** |
| `LLM_BASE_URL`      | `http://<Ollama 机器>:11434/v1`   | 默认编排不启本地 ollama，agent 会去连一个不存在的服务                  |
| `JWT_COOKIE_SECURE` | 上了 HTTPS 后置 `true`              | 置 true 却没 HTTPS → Cookie 存不下，登录后一刷新就退出             |
| `MAIL_LOGO_URL`     | `https://example.com/logo2.png` | 邮件里 logo 位置裂图                                      |

#### 3. 启动

```bash
cp .env.example .env     # 首次必须，凭据缺失时 compose 会直接报错
docker compose up -d --build
```

默认起 7 个服务（mysql / redis / rustfs / rustfs-init / agent / backend / frontend）。


**只能单实例运行**：项目里有 8 个 `@Scheduled` 任务（邮件重试、通知清理、浏览量落库、敏感词热更、agent 同步等）都**没有分布式锁**，扩到多副本会重复执行。要横向扩容得先引入 ShedLock 之类。
Ollama 归在 `local-llm` profile，两机部署时不在这台起；单机跑全栈用 `--profile local-llm`。

