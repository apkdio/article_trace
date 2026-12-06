# article_trace_agent

> 为 [article_trace](../) 提供「文章检索 + 生成式问答」能力的独立 Python 微服务。

本服务是一个与主 Java 项目**完全隔离**的 RPC 微服务：不共享任何运行时代码，只通过一份
**gRPC 接口契约（protobuf）** 与 `article_trace` 通信。Java 侧负责文章数据的读写，本服务
只负责「把文章索引起来 + 回答用户问题」。

---

## 定位与隔离原则

| 角色 | 谁 | 职责 |
|------|-----|------|
| 主项目 | `article_trace`（Java, SpringBoot） | 文章增删改查、用户、审核、前端展示 |
| 本服务 | `article_trace_agent`（Python） | 文章检索（双路召回）+ LLM 生成答案 |
| 通信 | gRPC（protobuf 契约） | Java ↔ Python 之间唯一的耦合点 |

- **代码层面无关联**：两边只复制同一份 `proto/article_agent.proto`，各自生成 stub，互不 import。
- **数据只在 Java 侧**：文章正文在 RustFS、元数据在 MySQL；本服务不连数据库，只接收 Java 推送来的内容。

```
┌─────────────────────────┐         gRPC(protobuf)          ┌──────────────────────────┐
│   article_trace (Java)   │  ◄──────────────────────────►  │  article_agent (Python)  │
│  SpringBoot 主应用        │     仅通过 proto 契约通信         │  独立进程 / 独立服务        │
│  ├ 文章发布/更新/删除       │  Ingest / Delete / Ask / Sync  │  ├ gRPC server            │
│  └ RPC Client (stub)     │ ─────────────────────────────► │  ├ 双路召回(dense+sparse)  │
│     读 RustFS 正文 → 推送  │ ◄───────────────────────────── │  ├ RRF 融合               │
│     用户提问 → 取答案      │                               │  └ LLM 生成答案           │
└─────────────────────────┘                               └──────────────────────────┘
```

---

## 技术栈

| 层 | 技术 |
|----|------|
| RPC | gRPC + Protobuf（`grpcio` / `grpcio-tools`） |
| 稠密检索 | ChromaDB（向量库）+ bge-m3 embedding |
| 稀疏检索 | BM25（`rank-bm25`，中文字符级分词） |
| 融合 | RRF（倒数排名融合） |
| 生成模型 | qwen2.5（本地 Ollama，OpenAI 兼容端点） |
| 框架支撑 | langchain（Chroma / OpenAI 兼容封装） |

双路召回 + 基础问答内核抽取自 [clean_robot_agent](../../clean_robot_agent/)，剔除了其中的
意图分类、SOP、售后网点等业务逻辑，只保留「稠密 + 稀疏 → RRF 融合 → LLM 生成」这条主链。

---

## 目录结构

```
article_trace_agent/
├── proto/                     # 接口契约（唯一与 Java 共享，见 proto/README.md）
│   ├── article_agent.proto    # 服务 + 消息定义
│   └── README.md              # 契约说明 + 两端代码生成命令
├── tools/                     # 检索/问答内核
│   ├── vector_store.py        # 文章入库/删除（按 article_id 幂等）+ 稠密检索 + BM25 重建
│   ├── hybrid_retriever.py    # 双路召回编排（dense + sparse → RRF）
│   ├── article_agent.py       # 问答编排：检索 → 按文章分组 → LLM 生成
│   ├── sparse_retriever.py    # BM25 稀疏检索（含 pickle 缓存）
│   ├── rrf_fusion.py          # RRF 融合（按 chunk_id 去重）
│   ├── llm_tool.py            # LLM / Embedding 工厂（默认 Ollama，可切任意 OpenAI 兼容服务）
│   ├── context_store.py       # 多轮会话上下文（jsonl）
│   ├── html_util.py           # HTML → 纯文本清洗
│   └── path_tool.py / config_tool.py / log_tool.py / prompts_tool.py  # 支撑
├── server/                    # gRPC 服务
│   ├── server.py              # 服务入口（python -m server.server）
│   └── service_impl.py        # 10 个 RPC 方法实现（Search 待实现）
├── config/                    # agent / rag / chroma / prompts 配置（YAML，默认本地 Ollama）
├── prompts/                   # 系统提示词
├── generated/                 # grpc 生成的 *_pb2.py（生成产物，gitignore）
├── data/                      # 运行时产物：向量库 / pkl / 上下文（gitignore）
├── requirements.txt           # 依赖清单
└── README.md
```

---

## 接口契约（11 个 RPC 方法）

完整定义见 [proto/article_agent.proto](proto/article_agent.proto)，摘要如下：

| 方法 | 方向 | 作用 |
|------|------|------|
| `IngestArticle` | Java → Python | 单篇推送/覆盖（按 `article.id` 幂等） |
| `BatchIngestArticles` | Java → Python | 批量推送/覆盖 |
| `DeleteArticles` | Java → Python | 删除若干篇（下线/删除时） |
| `SyncArticles` | Java → Python | 全量/增量流式同步（客户端流式） |
| `Ask` | Java ⇄ Python | 检索 + LLM 流式生成答案（服务端流式，首条回传 `session_id`） |
| `Search` | Java → Python | **只召回不生成**的站内搜索（BM25 + 向量 + RRF）；索引为空或两路检索都失败时回 `ok=False`，Java 侧据此降级为标题匹配 |
| `ListSessions` | Java → Python | 列出会话（按更新时间倒序，可按 `session_ids` 过滤） |
| `GetSessionMessages` | Java → Python | 获取会话历史消息（可限制条数） |
| `DeleteSession` | Java → Python | 删除会话 |
| `ListIds` | Java → Python | 列出已索引文章 id（供全量对账清理幽灵条目） |
| `Health` | Java → Python | 健康探活 + 入库统计 |

要点：

- **会话管理**：多轮对话历史持久化在 agent 侧（`data/context/*.jsonl`）；Java 侧只维护「用户 ↔ 会话 id」映射（Redis）实现按用户隔离，agent 不感知用户。
- 入库**幂等**：按 `article.id` 覆盖；版本（`update_time` + 分类 + 清洗后正文哈希）一致时直接跳过，超时重推只做确认、不再重新 embedding。
- `Article` 消息携带 `category_name / author / cover_url` 等 Java 侧联查好的字段，本服务不回查数据库。
- `MatchedArticle` 只回**摘要片段**，正文由 Java 按 id 从 RustFS 自取，避免大文本来回传。
- 站内搜索只召回不生成：单路检索失败退化为另一路（稠密挂了走 BM25，反之亦然）；索引为空或两路都失败回 `ok=False`，由 Java 侧降级为标题匹配。embedding 端点与模型可经 `EMBED_BASE_URL` / `LLM_EMBED_MODEL` 覆盖。
- 命名空间版本化 `article.agent.v1`，将来不兼容变更走 `v2`。

---

## 检索与问答链路

```
用户提问 (Ask，服务端流式)
  → 稠密检索（Chroma + bge-m3 向量）
  → 稀疏检索（BM25 关键词）
  → RRF 融合去重 → top-k 分块
  → 按 article_id 分组，产出「命中文章列表」
  → 拼装 top 分块 + 对话历史 → LLM 生成答案
  → 流式返回：先发「命中文章列表」，再逐段发 LLM 答案增量
```

---

## 快速开始

### 1. 环境要求

- Python 3.13+（本仓库 venv 用 3.13.14）
- [Ollama](https://ollama.com)（本地运行，默认端口 `11434`）

### 2. 拉取模型

```bash
ollama pull bge-m3        # embedding 模型
ollama pull qwen2.5:7b    # 生成模型
```

### 3. 创建虚拟环境并安装依赖

```bash
uv venv --python 3.13              # 创建 .venv
uv pip install -r requirements.txt  # 安装依赖
```

> 也可用标准库方式：`python -m venv .venv` + `.venv\Scripts\pip install -r requirements.txt`。

### 4. 配置

`config/*.yaml` 已随仓库提供默认值（本地 Ollama，无密钥）。换端点有两种方式：

- **改 yaml**：`config/agent.yaml`（生成模型）与 `config/chroma.yaml`（embedding）里的
  `base_url / api_key / model`。
- **用环境变量覆盖**（推荐给容器与多机部署）：`LLM_BASE_URL`、`LLM_API_KEY`、`LLM_CHAT_MODEL`、
  `LLM_TEMPERATURE`，以及 embedding 单独用的 `EMBED_BASE_URL` / `EMBED_API_KEY` / `LLM_EMBED_MODEL`。

覆盖在 `load_config`（`tools/config_tool.py`）里统一应用，优先级为
**环境变量 > yaml > 内置默认值**；embedding 未单独指定时跟随 `LLM_*`，因此单端点只填 `LLM_BASE_URL` 即可。
Docker 部署下这些变量由 `.env` 透传到 agent 容器，见根目录 `.env.example`。

问答（`Ask`）与会话接口依赖生成模型：agent 按需自查 **`llm.base_url` / `llm.model` 是否已配置**，并 `GET {base_url}/models` 探活（结果缓存：可用 30s、不可用 10s）。任一不满足时这些接口直接返回「AI 助手未启用」，且**不创建会话、不落任何消息**；站内搜索与检索不依赖 LLM，不受影响。探活要求端点为 OpenAI 兼容并实现 `/models`。

不需要 LLM 的部署（只开站内搜索）：把 `config/agent.yaml` 的 `llm:` 整段删掉，门禁会立刻判「未配置」、零网络探活；注意**环境变量置空不生效**（覆盖逻辑会跳过空值），只能改 yaml。

另有两个服务侧变量：`AGENT_SHARED_KEY`（Java→agent 共享密钥，走 gRPC metadata `x-agent-key`）——**单向判断**：
agent 侧配了就校验、没配就不校验；所以**先配 Java 侧、再配 agent 侧**，反过来（agent 已配而客户端不带密钥）
所有 RPC 会被 `UNAUTHENTICATED` 拒。
`AGENT_BIND`（监听地址，默认 `[::]`，仅内网部署时建议收绑到具体网卡地址）。

### 5. 生成 stub（仅 proto 变更后需要）

```bash
python -m grpc_tools.protoc -I proto \
    --python_out=generated --grpc_python_out=generated \
    proto/article_agent.proto
```

> 当前仓库的 `generated/` 已生成过；只有改动了 `proto/article_agent.proto` 才需重新生成。

### 6. 启动服务

```bash
python -m server.server        # 默认监听 50051，AGENT_PORT 环境变量可覆盖
```

启动成功日志：`[gRPC] article_agent listening on :50051`。Java 侧用 `localhost:50051` 连接。

---

## 与主项目的数据流

```mermaid
sequenceDiagram
    participant J as article_trace(Java)
    participant R as Redis
    participant P as article_agent(Python)

    Note over J,P: 写链路（Redis 攒批 + 定时推送）
    J->>R: 文章增删改 → 写入待处理 id（ingest/delete 两个 set）
    J->>J: AgentSyncTask 定时(5min) 读 Redis
    J->>P: gRPC BatchIngestArticles / DeleteArticles（批量）
    P->>P: 清洗 HTML → 分块 → 批量入库(幂等) → 重建 BM25
    P-->>J: BatchIngestReply / DeleteReply

    Note over J,P: 问答链路（流式）
    J->>P: gRPC Ask(query, session_id?)
    P->>P: 双路召回 → 按文章分组 → LLM 流式生成
    P-->>J: stream AskStreamChunk（命中文章 → 答案增量）
    J-->>J: 返回前端
```

---

## 开发进度

- [x] 接口契约 `proto/article_agent.proto`（含两端代码生成说明）
- [x] 双路召回内核抽取（BM25 / RRF / LLM 工厂 / 会话上下文 / HTML 清洗）
- [x] 文章级向量库：入库 / 删除 / 分块（按 `article.id` 幂等）
- [x] 双路召回编排 `hybrid_retriever`
- [x] 问答编排：检索 → 分组 → LLM 生成
- [x] gRPC server：实现 11 个 RPC 方法
- [x] 站内搜索 Search RPC（双路召回 + RRF；索引为空 / 单路失败降级）
- [x] 配置与系统提示词（agent / rag / chroma / prompts）
- [x] `requirements.txt` + venv 创建 + stub 生成
- [x] Java 侧 client + Redis 攒批定时同步（AgentSyncTask：增量 + 全量对账）
- [x] 批量入库优化（一次删旧、一次写新、一次 embedding，`ok` 语义对齐失败重试）
- [x] 入库按版本跳过（`update_time` + 分类 + 正文哈希一致即确认，超时重推不重复 embedding）
- [x] 多会话管理（ListSessions / GetSessionMessages / DeleteSession + Ask 回传 session_id）
- [x] 输出信任边界（参考资料定界 / 引用来源校验 / LLM 失败不落库 / retrieval_only 不回正文）
- [x] ListIds 对账接口 + 共享密钥鉴权（`x-agent-key`）+ 可配监听地址
- [x] LLM 可用性门禁（配置 + `/models` 探活；不可用时问答/会话回未启用且不建会话）
