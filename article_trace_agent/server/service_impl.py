"""gRPC 服务实现：把 RPC 方法映射到检索/问答内核。"""

import functools

import grpc

import article_agent_pb2 as pb
import article_agent_pb2_grpc as pb_grpc

from tools.article_agent import LLM_DISABLED_TEXT
from tools.article_agent import ask_stream as core_ask_stream
from tools.article_agent import search_articles as core_search_articles
from tools.config_tool import load_config
from tools.context_store import delete_session, ensure_session_id, get_messages, list_sessions
from tools.llm_tool import llm_status
from tools.log_tool import get_logger
from tools.vector_store import (
    chunk_count,
    delete_articles,
    ingest_article,
    ingest_articles,
    list_collections_info,
    list_indexed_ids,
)

logger = get_logger(name="grpc_service")

_KEY_NAME = "x-agent-key"
_shared_key = ""   # 启动时由 server.py 注入；为空表示不启用鉴权（两侧未配好时不致断链）


def set_shared_key(key: str) -> None:
    """注入 Java→agent 的共享密钥。"""
    global _shared_key
    _shared_key = key or ""


def _authorized(context) -> bool:
    if not _shared_key:
        return True
    md = dict(context.invocation_metadata() or [])
    return md.get(_KEY_NAME) == _shared_key


def _article_to_dict(a) -> dict:
    """proto Article → 内核使用的 dict。"""
    return {
        "id": a.id,
        "title": a.title,
        "content": a.content,
        "state": a.state,
        "category_id": a.category_id,
        "category_name": a.category_name,
        "cover_url": a.cover_url,
        "views": a.views,
        "create_time": a.create_time,
        "update_time": a.update_time,
        "author": a.author,
    }


def _guard(reply_cls):
    """RPC 异常兜底：内部异常统一转成 ok=False 的 reply，不裸抛成 gRPC INTERNAL。"""
    def deco(fn):
        @functools.wraps(fn)
        def wrapper(self, request, context):
            if not _authorized(context):
                context.abort(grpc.StatusCode.UNAUTHENTICATED, "invalid agent key")
            try:
                return fn(self, request, context)
            except Exception as e:
                logger.exception("RPC %s failed: %s", fn.__name__, e)
                return reply_cls(ok=False, message=str(e))
        return wrapper
    return deco


class ArticleAgentServicer(pb_grpc.ArticleAgentServiceServicer):
    @_guard(pb.IngestReply)
    def IngestArticle(self, request, context):
        result = ingest_article(_article_to_dict(request.article))
        ok = result.get("status") == "ok"
        return pb.IngestReply(
            ok=ok,
            article_id=request.article.id,
            message=result.get("message", ""),
        )

    @_guard(pb.BatchIngestReply)
    def BatchIngestArticles(self, request, context):
        result = ingest_articles([_article_to_dict(a) for a in request.articles])
        return pb.BatchIngestReply(
            ok=(result.get("failed", 0) == 0),
            ingested=result.get("ingested", 0),
            failed=result.get("failed", 0),
            message=result.get("message", ""),
        )

    @_guard(pb.DeleteReply)
    def DeleteArticles(self, request, context):
        result = delete_articles(list(request.article_ids))
        return pb.DeleteReply(
            ok=True,
            deleted=result.get("deleted", 0),
            message=result.get("message", ""),
        )

    @_guard(pb.SyncReply)
    def SyncArticles(self, request_iterator, context):
        articles = [_article_to_dict(a) for a in request_iterator]
        result = ingest_articles(articles)
        return pb.SyncReply(
            ok=(result.get("failed", 0) == 0),
            ingested=result.get("ingested", 0),
            failed=result.get("failed", 0),
            message=result.get("message", ""),
        )

    def Ask(self, request, context):
        if not _authorized(context):
            context.abort(grpc.StatusCode.UNAUTHENTICATED, "invalid agent key")
        try:
            for item in core_ask_stream(
                request.query,
                session_id=request.session_id or None,
                category_id=request.category_id or None,
                top_k=request.top_k or None,
            ):
                matched = [
                    pb.MatchedArticle(
                        id=a["id"],
                        title=a["title"],
                        category_name=a["category_name"],
                        snippet=a["snippet"],
                        score=a["score"],
                    )
                    for a in item.get("articles", [])
                ]
                yield pb.AskStreamChunk(
                    ok=item.get("ok", True),
                    articles=matched,
                    delta=item.get("delta", ""),
                    session_id=item.get("session_id", ""),
                    message=item.get("message", ""),
                )
        except Exception as e:
            logger.error("Ask stream failed: %s", e)
            yield pb.AskStreamChunk(ok=False, message=str(e))

    @_guard(pb.SearchReply)
    def Search(self, request, context):
        q = (request.query or "").strip()
        if not q:
            return pb.SearchReply(ok=False, message="empty query")
        hits = core_search_articles(
            q,
            top_k=request.top_k or None,
            category_id=request.category_id or None,
        )
        # 索引为空时召回必然为空：回 ok=False，让 Java 侧降级为标题匹配
        if not hits and chunk_count() == 0:
            return pb.SearchReply(ok=False, message="index empty")
        articles = [
            pb.MatchedArticle(
                id=a["id"],
                title=a["title"],
                category_name=a["category_name"],
                snippet=a["snippet"],
                score=a["score"],
            )
            for a in hits
        ]
        return pb.SearchReply(ok=True, articles=articles, message="")

    @_guard(pb.ListSessionsReply)
    def ListSessions(self, request, context):
        # 问答/会话能力依赖 LLM：未配置或不可达时整体视为未启用，不让前端拿到「空历史」
        if not llm_status()["enabled"]:
            return pb.ListSessionsReply(ok=False, message=LLM_DISABLED_TEXT)
        sessions = list_sessions(list(request.session_ids) or None)
        summaries = [
            pb.SessionSummary(
                session_id=s["session_id"],
                title=s.get("title", ""),
                message_count=s.get("messages", 0),
                updated_at=s.get("updated_at", ""),
            )
            for s in sessions
        ]
        return pb.ListSessionsReply(ok=True, sessions=summaries, message="")

    @_guard(pb.GetSessionMessagesReply)
    def GetSessionMessages(self, request, context):
        if not llm_status()["enabled"]:
            return pb.GetSessionMessagesReply(ok=False, message=LLM_DISABLED_TEXT)
        # 会话 ID 必须是合法 UUID：非法/空一律归一成随机 id，读不到任何数据（防路径穿越）
        msgs = get_messages(ensure_session_id(request.session_id), request.limit)
        out = [
            pb.ChatMessage(
                role=m.get("role", ""),
                content=m.get("content", ""),
                ts=m.get("ts", ""),
            )
            for m in msgs
        ]
        return pb.GetSessionMessagesReply(ok=True, messages=out, message="")

    @_guard(pb.DeleteSessionReply)
    def DeleteSession(self, request, context):
        if not llm_status()["enabled"]:
            return pb.DeleteSessionReply(ok=False, message=LLM_DISABLED_TEXT)
        # 幂等：会话不存在也返回成功；会话 ID 归一成合法 UUID，避免越权删除
        delete_session(ensure_session_id(request.session_id))
        return pb.DeleteSessionReply(ok=True, message="")

    @_guard(pb.ListIdsReply)
    def ListIds(self, request, context):
        return pb.ListIdsReply(ok=True, article_ids=list_indexed_ids(), message="")

    @_guard(pb.HealthReply)
    def Health(self, request, context):
        info = list_collections_info()
        agent_cfg = load_config("agent")
        chroma_cfg = load_config("chroma")
        available = llm_status()["enabled"]
        return pb.HealthReply(
            ok=available,
            article_count=info.get("article_count", 0),
            chunk_count=info.get("chunk_count", 0),
            # 不可用时不报模型名，免得运维误判问答可用
            chat_model=agent_cfg.get("llm", {}).get("model", "") if available else "",
            embedding_model=chroma_cfg.get("embedding", {}).get("model", ""),
        )
