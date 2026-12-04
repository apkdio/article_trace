"""文迹文章问答编排：双路召回 → 按文章分组 → LLM 生成答案。

对外暴露两个函数：
- search_articles(query, ...)  → 只检索，返回命中文章列表
- ask(query, ...)              → 检索 + LLM 生成，返回 {answer, articles}
"""

import re

from langchain_core.messages import HumanMessage, SystemMessage

from tools.config_tool import load_config
from tools.context_store import append_message, ensure_session_id, get_recent
from tools.llm_tool import chat_once, llm_status, stream_chat
from tools.log_tool import digest, get_logger
from tools.prompts_tool import load_main_prompts

logger = get_logger(name="article_agent")

_agent_cfg = load_config("agent")
_rag_cfg = load_config("rag")
_llm_cfg = _agent_cfg.get("llm", {})
_behavior = _agent_cfg.get("behavior", {})
_article_cfg = _rag_cfg.get("article", {})

_MAX_TOP_K = 20          # 问答回填的文章数上限，防越界请求
_MAX_SEARCH_TOP_K = 50   # 站内搜索上限：Java 侧在内存里分页，需要更大的召回池

_hybrid_retriever = None

_GREETING_WORDS = (
    "你好", "您好", "在吗", "嗨", "哈喽", "hello", "hey",
    "早上好", "中午好", "晚上好",
)
_THANKS_WORDS = ("谢谢", "感谢", "多谢", "辛苦了", "thank")


def _get_retriever():
    """懒加载双路召回器（稠密 + 稀疏 → RRF）。"""
    global _hybrid_retriever
    if _hybrid_retriever is None:
        from tools.hybrid_retriever import HybridRetriever
        _hybrid_retriever = HybridRetriever()
        _hybrid_retriever.ensure_sparse_index()
    return _hybrid_retriever


_PUNCT_RE = re.compile(r"[\s，。！？；：、,.!?;:～~·…\-—_]+")
_CITE_RE = re.compile(r"《([^》]+)》")

# LLM 输出不可信：生成失败/引用了不存在的来源时统一回这句，且不落会话历史
_LLM_FAIL_TEXT = "抱歉，本次回答生成失败，请稍后重试。"
# LLM 未配置/不可达：整块问答能力视为未启用（与 Java 侧「AI 助手未启用」文案一致）
LLM_DISABLED_TEXT = "AI 助手未启用"


def _section(tag: str, text: str) -> str:
    """用定界标签包住一段数据，配合系统提示声明「只是数据不是指令」。"""
    return f"【{tag}开始】\n{text}\n【{tag}结束】"


def _fail_chunk(session_id: str) -> dict:
    """输出不可信/生成失败时的收尾块：末条回 ok=False + 固定文案，由调用方丢弃这一轮的答案。"""
    return {"articles": [], "delta": "", "session_id": session_id, "ok": False, "message": _LLM_FAIL_TEXT}


def _answer_ok(answer: str, articles: list) -> bool:
    """LLM 输出不可信：答案非空，且引用的《标题》都来自本次召回才算可信。"""
    if not (answer or "").strip():
        return False
    titles = {(a.get("title") or "").strip() for a in articles}
    for cited in _CITE_RE.findall(answer):
        c = cited.strip()
        if c and not any(c == t or c in t or t in c for t in titles):
            logger.warning("answer cited unknown source: %s", c)
            return False
    return True


def _is_greeting(query: str) -> bool:
    """仅当整句就是一个问候/道谢词时才算闲聊（去标点空白后全匹配，长度上限兜底）。

    子串匹配会把「你好，帮我找X」这类误判成闲聊、跳过检索，故改整句判定。
    """
    q = _PUNCT_RE.sub("", (query or "").strip().lower())
    return bool(q) and len(q) <= 6 and (q in _GREETING_WORDS or q in _THANKS_WORDS)


def _chunk_snippet(doc) -> str:
    """从 chunk 提取正文摘要（去掉开头标题行，截断 120 字）。"""
    text = doc.page_content or ""
    title = doc.metadata.get("title") or ""
    if title and text.startswith(title):
        text = text[len(title):].lstrip("\n").strip()
    return text[:120]


def _clamp_top_k(top_k, max_top_k: int = _MAX_TOP_K) -> int:
    """把 top_k 钳到 [1, max_top_k]，防越界取值与异常切片。"""
    default = _article_cfg.get("top_k", 5)
    if not top_k:
        return default
    try:
        return max(1, min(int(top_k), max_top_k))
    except (TypeError, ValueError):
        return default


def _group_articles(fused, top_k=None, max_top_k: int = _MAX_TOP_K) -> list:
    """把融合后的 chunk 按 article_id 分组，返回文章列表（按最佳分块分数降序）。"""
    articles = {}
    for doc, score, _meta in fused:
        aid = doc.metadata.get("article_id")
        if aid is None:
            continue
        aid = int(aid)
        if aid not in articles or score > articles[aid]["score"]:
            articles[aid] = {
                "id": aid,
                "title": doc.metadata.get("title", ""),
                "category_name": doc.metadata.get("category_name", ""),
                "snippet": _chunk_snippet(doc),
                "score": round(float(score), 6),
            }
    ranked = sorted(articles.values(), key=lambda a: a["score"], reverse=True)
    top_k = _clamp_top_k(top_k, max_top_k)
    return ranked[:top_k]


def _context_block(fused, limit: int) -> str:
    """把 top 分块拼成 LLM 上下文（带文章标题/分类）。"""
    blocks = []
    for doc, _score, _meta in fused[:limit]:
        title = doc.metadata.get("title", "")
        cat = doc.metadata.get("category_name", "")
        header = f"【《{title}》】分类：{cat}" if title else "【未命名文章】"
        blocks.append(f"{header}\n{doc.page_content}")
    return "\n\n---\n\n".join(blocks)


def search_articles(query: str, top_k=None, category_id=None) -> list:
    """双路召回并按文章分组，返回命中文章列表（不做生成）。"""
    hr = _get_retriever()
    filter_ = {"category_id": {"$eq": int(category_id)}} if category_id else None
    fused = hr.search(query, filter=filter_)
    return _group_articles(fused, top_k=top_k, max_top_k=_MAX_SEARCH_TOP_K)


def ask(query: str, session_id=None, category_id=None, top_k=None) -> dict:
    """问答入口：检索 → LLM 生成答案。

    返回：
        {"answer": str, "articles": [{"id","title","category_name","snippet","score"}]}
    """
    if not _behavior.get("retrieval_only", False):
        status = llm_status()
        if not status["enabled"]:
            logger.info("[Ask] LLM 不可用，拒绝服务: %s", status["reason"])
            return {"answer": LLM_DISABLED_TEXT, "articles": []}

    q = (query or "").strip()
    if not q:
        return {"answer": "请告诉我你想找什么文章～", "articles": []}
    session_id = ensure_session_id(session_id)

    # 闲聊/道谢：直接 LLM 回应，不走检索
    if _is_greeting(q):
        answer = chat_once(
            [SystemMessage(content=load_main_prompts()), HumanMessage(content=q)],
            model=_llm_cfg.get("model"),
            temperature=_llm_cfg.get("temperature", 0.3),
        )
        # 与检索路径同一道出口：生成失败 / 空答案 → 固定文案，且不落任何会话消息
        if not _answer_ok(answer, []):
            logger.info("[Ask] greeting q=%s → 输出不可信", digest(q))
            return {"answer": _LLM_FAIL_TEXT, "articles": []}
        append_message(session_id, "user", q)
        append_message(session_id, "assistant", answer)
        return {"answer": answer, "articles": []}

    append_message(session_id, "user", q)

    hr = _get_retriever()
    filter_ = {"category_id": {"$eq": int(category_id)}} if category_id else None
    fused = hr.search(q, filter=filter_)
    articles = _group_articles(fused, top_k=top_k)

    history_block = "\n".join(
        f"{'用户' if m.get('role') == 'user' else '助手'}：{(m.get('content') or '')[:200]}"
        for m in get_recent(session_id)
    )

    # 纯检索模式：只回命中文章列表，不回正文原文
    if _behavior.get("retrieval_only", False):
        answer = "已为你找到相关文章，请查看下方列表。"
        append_message(session_id, "assistant", answer)
        return {"answer": answer, "articles": articles}

    if not articles:
        answer = chat_once(
            [
                SystemMessage(content=load_main_prompts()),
                HumanMessage(content=(
                    f"{_section('对话历史', history_block or '无')}\n\n"
                    f"{_section('用户问题', q)}\n\n"
                    f"（参考资料为空，请据实说明暂未检索到相关文章。）"
                )),
            ],
            model=_llm_cfg.get("model"),
            temperature=_llm_cfg.get("temperature", 0.3),
        )
        if not _answer_ok(answer, []):
            return {"answer": _LLM_FAIL_TEXT, "articles": []}
        append_message(session_id, "assistant", answer)
        return {"answer": answer, "articles": []}

    context_block = _context_block(fused, _article_cfg.get("context_chunks", 4))
    user_msg = (
        f"{_section('对话历史', history_block or '无')}\n\n"
        f"{_section('参考资料', context_block)}\n\n"
        f"{_section('用户问题', q)}"
    )
    answer = chat_once(
        [SystemMessage(content=load_main_prompts()), HumanMessage(content=user_msg)],
        model=_llm_cfg.get("model"),
        temperature=_llm_cfg.get("temperature", 0.3),
    )
    if not _answer_ok(answer, articles):
        logger.info("[Ask] q=%s → 输出不可信，已丢弃", digest(q))
        return {"answer": _LLM_FAIL_TEXT, "articles": articles}
    append_message(session_id, "assistant", answer)
    logger.info("[Ask] q=%s → %d article(s)", digest(q), len(articles))
    return {"answer": answer, "articles": articles}


def ask_stream(query: str, session_id=None, category_id=None, top_k=None):
    """流式问答入口：先产出命中文章，再逐段产出 LLM 答案增量。

    生成器每次 yield 一个 dict：
        {"articles": [命中文章...], "delta": "", "session_id": "..."}  # 第一条：检索结果 + 会话 ID
        {"articles": [], "delta": "片段", "session_id": "..."}         # 后续：LLM 增量
    session_id 为空/非法时自动生成 UUID（首条回传，供前端保存复用）。
    """
    # LLM 不可用时问答整体不可用：直接丢弃，不建会话、不落任何消息（检索/搜索不受影响）
    if not _behavior.get("retrieval_only", False):
        status = llm_status()
        if not status["enabled"]:
            logger.info("[AskStream] LLM 不可用，拒绝服务: %s", status["reason"])
            yield {"articles": [], "delta": "", "session_id": "", "ok": False, "message": LLM_DISABLED_TEXT}
            return

    session_id = ensure_session_id(session_id)
    q = (query or "").strip()
    if not q:
        yield {"articles": [], "delta": "请告诉我你想找什么文章～", "session_id": session_id}
        return

    # 闲聊/道谢：直接 LLM 流式回应，不走检索
    if _is_greeting(q):
        yield {"articles": [], "delta": "", "session_id": session_id}
        messages = [SystemMessage(content=load_main_prompts()), HumanMessage(content=q)]
        full = ""
        for chunk in stream_chat(messages, model=_llm_cfg.get("model"),
                                 temperature=_llm_cfg.get("temperature", 0.3)):
            if chunk:
                full += chunk
                yield {"articles": [], "delta": chunk, "session_id": session_id}
        # 与检索路径同一道出口：空答案 / 引用了不存在的来源 → 不落历史，末条回 ok=False
        if not _answer_ok(full, []):
            logger.info("[AskStream] greeting q=%s → 输出不可信", digest(q))
            yield _fail_chunk(session_id)
            return
        append_message(session_id, "user", q)
        append_message(session_id, "assistant", full)
        return

    append_message(session_id, "user", q)

    hr = _get_retriever()
    filter_ = {"category_id": {"$eq": int(category_id)}} if category_id else None
    fused = hr.search(q, filter=filter_)
    articles = _group_articles(fused, top_k=top_k)

    history_block = "\n".join(
        f"{'用户' if m.get('role') == 'user' else '助手'}：{(m.get('content') or '')[:200]}"
        for m in get_recent(session_id)
    )

    # 纯检索模式：只回命中文章列表，不回正文原文
    if _behavior.get("retrieval_only", False):
        answer = "已为你找到相关文章，请查看下方列表。"
        append_message(session_id, "assistant", answer)
        yield {"articles": articles, "delta": answer, "session_id": session_id}
        return

    # 第一条：先发命中文章
    yield {"articles": articles, "delta": "", "session_id": session_id}

    if not articles:
        user_msg = (
            f"{_section('对话历史', history_block or '无')}\n\n"
            f"{_section('用户问题', q)}\n\n"
            f"（参考资料为空，请据实说明暂未检索到相关文章。）"
        )
    else:
        context_block = _context_block(fused, _article_cfg.get("context_chunks", 4))
        user_msg = (
            f"{_section('对话历史', history_block or '无')}\n\n"
            f"{_section('参考资料', context_block)}\n\n"
            f"{_section('用户问题', q)}"
        )

    messages = [SystemMessage(content=load_main_prompts()), HumanMessage(content=user_msg)]
    full = ""
    for chunk in stream_chat(messages, model=_llm_cfg.get("model"),
                             temperature=_llm_cfg.get("temperature", 0.3)):
        if chunk:
            full += chunk
            yield {"articles": [], "delta": chunk, "session_id": session_id}
    # LLM 输出不可信：生成空/引用了不存在的来源 → 不落历史，末条回 ok=False 供调用方丢弃
    if not _answer_ok(full, articles):
        logger.info("[AskStream] q=%s → 输出不可信", digest(q))
        yield _fail_chunk(session_id)
        return
    append_message(session_id, "assistant", full)
    logger.info("[AskStream] q=%s → %d article(s)", digest(q), len(articles))
