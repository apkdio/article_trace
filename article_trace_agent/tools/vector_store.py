"""向量库模块：文章入库 / 删除 / 稠密检索（Chroma + bge-m3）。

文章正文由 Java 侧推送（纯文本或 HTML），本模块负责：
- HTML 清洗 → 分块
- 按 article_id 幂等入库（重推覆盖）
- 删除指定文章
- 稠密检索（DenseRetriever）
- 从 Chroma 重建 BM25 稀疏索引
"""

import hashlib
import os
import threading
import time

from langchain_chroma import Chroma
from langchain_core.documents import Document
from langchain_text_splitters import RecursiveCharacterTextSplitter

from tools.config_tool import load_config
from tools.html_util import html_to_text
from tools.llm_tool import get_embedding_model
from tools.log_tool import digest, get_logger
from tools.path_tool import get_abs_path

logger = get_logger(name="vector_store")

_chroma_cfg = load_config("chroma")
_rag_cfg = load_config("rag")

# 索引脏标记：入库/删除后置 True，供双路召回在下次检索前重建稀疏索引
_index_dirty = False

# 入库串行锁：同一进程内避免「上一批还在跑、下一批又进来」并发写同一篇文章
_ingest_lock = threading.Lock()


def _get_splitter() -> RecursiveCharacterTextSplitter:
    chunk_cfg = _rag_cfg.get("chunk", {})
    return RecursiveCharacterTextSplitter(
        chunk_size=chunk_cfg.get("chunk_size", 600),
        chunk_overlap=chunk_cfg.get("chunk_overlap", 60),
        separators=chunk_cfg.get("separators", ["\n\n", "\n", "。", "！", "？", "；", " ", ""]),
        add_start_index=True,
    )


def _get_persist_dir() -> str:
    path = get_abs_path(_chroma_cfg.get("persist_dir", "data/vector_store"))
    os.makedirs(path, exist_ok=True)
    return path


def _get_collection_name() -> str:
    return _chroma_cfg.get("collection_name", "article_kb")


def get_vector_store() -> Chroma:
    """返回持久化的 Chroma 实例（本地 embedding）。"""
    embedding = get_embedding_model(
        model=_chroma_cfg["embedding"]["model"],
        base_url=_chroma_cfg["embedding"]["base_url"],
        api_key=_chroma_cfg["embedding"]["api_key"],
        # 请求超时：embedding 端卡住时尽快抛错，交给 hybrid_retriever 降级到 BM25
        request_timeout=_chroma_cfg["embedding"].get("request_timeout", 3),
    )
    return Chroma(
        collection_name=_get_collection_name(),
        embedding_function=embedding,
        persist_directory=_get_persist_dir(),
        collection_metadata={"hnsw:space": "cosine"},
    )


# ---------------------------------------------------------------------------
# 索引脏标记
# ---------------------------------------------------------------------------

def mark_index_dirty() -> None:
    global _index_dirty
    _index_dirty = True


def is_index_dirty() -> bool:
    return _index_dirty


def _clear_index_dirty() -> None:
    global _index_dirty
    _index_dirty = False


# ---------------------------------------------------------------------------
# 文章 → chunks
# ---------------------------------------------------------------------------

def _clean_article(article: dict) -> dict:
    """清洗文章标题与正文（HTML → 纯文本），返回规整后的文章 dict。"""
    art = dict(article)
    art["title"] = html_to_text(art.get("title") or "")
    art["content"] = html_to_text(art.get("content") or "")
    return art


def _content_hash(title: str, content: str) -> str:
    """版本指纹：清洗后的标题 + 正文。update_time 只到秒，同秒保存靠它兜底。"""
    return hashlib.md5(f"{title}\n{content}".encode("utf-8")).hexdigest()


def _version_fields(art: dict):
    """版本三元组 (update_time, category_id, content_hash)；art 必须已 _clean_article。"""
    title = (art.get("title") or "").strip()
    content = (art.get("content") or "").strip()
    category_id = int(art["category_id"]) if art.get("category_id") is not None else None
    return (art.get("update_time") or "", category_id, _content_hash(title, content))


def _same_version(existing: dict | None, article: dict) -> bool:
    """已入库版本与本次推送一致时无需重建；老数据没存哈希，按不一致处理。"""
    if not existing or not existing.get("content_hash"):
        return False
    update_time, category_id, content_hash = _version_fields(_clean_article(article))
    return (
        (existing.get("update_time") or "") == update_time
        and existing.get("category_id") == category_id
        and existing.get("content_hash") == content_hash
    )


def _existing_versions(store, article_ids: list) -> dict:
    """一次 $in 查询取回这批文章已入库的版本元数据（同篇各块字段一致，取首块即可）。"""
    ids = [int(a) for a in article_ids if a is not None]
    if not ids:
        return {}
    data = store._collection.get(where={"article_id": {"$in": ids}}, include=["metadatas"])
    versions = {}
    for meta in (data.get("metadatas") or []):
        if not meta:
            continue
        aid = meta.get("article_id")
        if isinstance(aid, int) and aid not in versions:
            versions[aid] = meta
    return versions


def _article_to_chunks(article: dict):
    """把一篇文章切成 chunks，返回 (documents, ids)。"""
    art = _clean_article(article)
    article_id = art.get("id")
    title = (art.get("title") or "").strip()
    content = (art.get("content") or "").strip()
    update_time, category_id, content_hash = _version_fields(art)

    texts = _get_splitter().split_text(content) if content else [""]
    docs, ids = [], []
    for i, chunk_text in enumerate(texts):
        page = f"{title}\n{chunk_text}" if title else chunk_text
        meta = {
            "article_id": int(article_id),
            "title": title,
            "category_name": art.get("category_name") or "",
            "chunk_index": i,
            "chunk_id": f"{article_id}:{i}",
            "create_time": art.get("create_time") or "",
            "update_time": update_time,
            "content_hash": content_hash,
            "views": int(art.get("views") or 0),
            "author": art.get("author") or "",
        }
        if category_id is not None:
            meta["category_id"] = category_id
        docs.append(Document(page_content=page, metadata=meta))
        ids.append(f"article-{article_id}-{i}")
    return docs, ids


# ---------------------------------------------------------------------------
# 入库 / 删除
# ---------------------------------------------------------------------------

def ingest_article(article: dict) -> dict:
    """单篇入库（幂等：版本一致直接跳过，否则先删旧 chunk 再写）。"""
    with _ingest_lock:
        art = _clean_article(article)
        article_id = art.get("id")
        if article_id is None:
            return {"status": "error", "article_id": None, "message": "article.id 缺失"}

        start = time.time()
        store = get_vector_store()
        existing = _existing_versions(store, [int(article_id)])
        if _same_version(existing.get(int(article_id)), article):
            logger.info("[Ingest] article_id=%s unchanged, skipped", article_id)
            return {"status": "ok", "article_id": article_id, "ingested": 0,
                    "skipped": 1, "chunks": 0, "message": "skipped=1"}

        docs, ids = _article_to_chunks(art)

        # 幂等：删除该文章旧 chunk（按 article_id）
        store._collection.delete(where={"article_id": {"$eq": int(article_id)}})
        if docs:
            store.add_documents(docs, ids=ids)

        mark_index_dirty()
        elapsed = round(time.time() - start, 2)
        logger.info("[Ingest] article_id=%s title=%.20s chunks=%d (%.2fs)",
                    article_id, art.get("title", ""), len(docs), elapsed)
        return {"status": "ok", "article_id": article_id, "ingested": 1, "skipped": 0,
                "chunks": len(docs), "elapsed": elapsed, "message": ""}


def ingest_articles(articles: list) -> dict:
    """批量入库（真批量：一次删旧、一次写新、一次 embedding；版本一致的跳过）。

    先按 id 一次 $in 查出已入库版本，只对变更的文章切块与重建，
    避免 Java 侧超时重推时把整批重新 embedding 一遍。
    """
    with _ingest_lock:
        valid = []
        failed = 0
        messages = []
        for art in articles:
            if art.get("id") is None:
                failed += 1
                messages.append("article.id 缺失")
                continue
            valid.append(art)

        store = get_vector_store() if valid else None
        existing = _existing_versions(store, [int(a["id"]) for a in valid]) if store else {}

        all_docs: list = []
        all_ids: list = []
        changed: list = []
        skipped = 0
        for art in valid:
            aid = int(art["id"])
            if _same_version(existing.get(aid), art):
                skipped += 1
                continue
            try:
                docs, ids = _article_to_chunks(art)
                all_docs.extend(docs)
                all_ids.extend(ids)
                changed.append(aid)
            except Exception as e:
                failed += 1
                messages.append(f"article {aid} 分块失败: {e}")

        if changed:
            store._collection.delete(where={"article_id": {"$in": changed}})
            if all_docs:
                store.add_documents(all_docs, ids=all_ids)
            mark_index_dirty()  # 只标记一次
            logger.info("[Ingest] batch: %d rebuilt, %d skipped, %d chunk(s)",
                        len(changed), skipped, len(all_docs))
        elif skipped:
            logger.info("[Ingest] batch: all %d article(s) unchanged, skipped", skipped)

        if skipped:
            messages.insert(0, f"skipped={skipped}")
        return {
            "status": "ok",
            "ingested": len(changed),
            "skipped": skipped,
            "failed": failed,
            "message": "; ".join(messages),
        }


def delete_articles(article_ids: list) -> dict:
    """删除指定文章的所有 chunk。"""
    ids = [int(a) for a in article_ids if a is not None]
    if not ids:
        return {"status": "ok", "deleted": 0}
    store = get_vector_store()
    store._collection.delete(where={"article_id": {"$in": ids}})
    mark_index_dirty()
    logger.info("[Delete] removed %d article(s)", len(ids))
    return {"status": "ok", "deleted": len(ids)}


# ---------------------------------------------------------------------------
# 稠密检索
# ---------------------------------------------------------------------------

class DenseRetriever:
    """基于 Chroma 的稠密（向量）检索器。"""

    def search(self, query: str, top_k: int | None = None, filter: dict | None = None):
        k = top_k if top_k is not None else _rag_cfg.get("retrieval", {}).get("dense_top_k", 10)
        store = get_vector_store()
        results = store.similarity_search_with_relevance_scores(query, k=k, filter=filter)
        logger.info("[Dense] q=%s filter=%s → %d results", digest(query), filter, len(results))
        return results


# ---------------------------------------------------------------------------
# 稀疏索引重建
# ---------------------------------------------------------------------------

def build_hybrid_index(sparse_retriever=None, force: bool = False) -> int:
    """读取 Chroma 里所有 chunk，构建 BM25（稀疏）索引。

    force=True 时跳过 pickle 缓存强制重建（用于入库/删除后的即时刷新）。
    """
    if sparse_retriever is None:
        from tools.sparse_retriever import SparseRetriever
        sparse_retriever = SparseRetriever()

    if not force and sparse_retriever.load():
        return len(sparse_retriever.chunks)

    store = get_vector_store()
    data = store._collection.get(include=["metadatas", "documents"])
    docs = [
        Document(page_content=text, metadata=meta or {})
        for text, meta in zip(data["documents"], data["metadatas"])
    ]
    sparse_retriever.index_documents(docs)
    sparse_retriever.save()
    _clear_index_dirty()
    return len(docs)


# ---------------------------------------------------------------------------
# 统计 / 重置
# ---------------------------------------------------------------------------

def _indexed_article_ids() -> set:
    """当前 collection 里去重后的 article_id 集合。"""
    store = get_vector_store()
    data = store._collection.get(include=["metadatas"])
    ids = set()
    for m in (data.get("metadatas") or []):
        aid = m.get("article_id") if m else None
        if isinstance(aid, int):
            ids.add(aid)
    return ids


def list_indexed_ids() -> list:
    """已索引文章 id 列表（升序），供 Java 侧全量对账清理幽灵条目。"""
    return sorted(_indexed_article_ids())


def chunk_count() -> int:
    """当前 collection 的分块数（只 count，不扫元数据；供降级判断用）。"""
    return get_vector_store()._collection.count()


def list_collections_info() -> dict:
    """返回 collection 基本统计（chunk 数、去重文章数）。"""
    store = get_vector_store()
    count = store._collection.count()
    return {
        "collection_name": _get_collection_name(),
        "chunk_count": count,
        "article_count": len(_indexed_article_ids()),
    }


def reset_collection() -> int:
    """清空当前 collection 的所有 chunk。返回清空前的数量。"""
    store = get_vector_store()
    count = store._collection.count()
    store._collection.delete(where={"chunk_id": {"$ne": "__never__"}})
    mark_index_dirty()
    logger.warning("[Reset] Cleared %d chunk(s) from collection.", count)
    return count
