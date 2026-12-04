"""混合检索器：稠密（向量）+ 稀疏（BM25）→ RRF 融合。

用法：
    hr = HybridRetriever()
    hr.ensure_sparse_index()
    fused = hr.search("有哪些关于机器学习的文章")  # [(doc, rrf_score, meta), ...]
"""

from __future__ import annotations

from typing import List, Tuple

from langchain_core.documents import Document

from tools.log_tool import digest, get_logger
from tools.rrf_fusion import reciprocal_rank_fusion
from tools.sparse_retriever import SparseRetriever
from tools.vector_store import DenseRetriever, build_hybrid_index, is_index_dirty

logger = get_logger(name="hybrid_retriever")


class HybridRetriever:
    """编排双路召回：稠密 + 稀疏 → RRF 融合。"""

    def __init__(self) -> None:
        self.dense = DenseRetriever()
        self.sparse = SparseRetriever()
        self._sparse_ready = False

    # ------------------------------------------------------------------
    # 索引
    # ------------------------------------------------------------------

    def ensure_sparse_index(self, force: bool = False) -> int:
        """构建/刷新 BM25 稀疏索引（入库后索引被标脏，会强制重建）。"""
        n = build_hybrid_index(self.sparse, force=force)
        self._sparse_ready = True
        logger.info("[Hybrid] Sparse index ready: %d chunks", n)
        return n

    # ------------------------------------------------------------------
    # 检索
    # ------------------------------------------------------------------

    def search(
        self, query: str, filter: dict | None = None
    ) -> List[Tuple[Document, float, dict]]:
        """执行稠密 + 稀疏检索，经 RRF 融合。

        返回：
            [(doc, rrf_score, meta), ...]，按 RRF 分数降序。
            meta = {"dense_rank", "sparse_rank", "rrf_score"}

        降级：单路失败只退化为另一路，两路都失败才抛错（上层转成 ok=False，由 Java 侧降级）。
        """
        dense_ok = sparse_ok = False
        dense_results: List[Tuple[Document, float]] = []
        sparse_results: List[Tuple[Document, float]] = []

        try:
            dense_results = self.dense.search(query, filter=filter)
            dense_ok = True
        except Exception as e:
            logger.warning("[Hybrid] dense retrieval failed, degrade to sparse: %s", e)

        try:
            if not self._sparse_ready or is_index_dirty():
                self.ensure_sparse_index(force=is_index_dirty())
            sparse_results = self.sparse.search(query, filter=filter)
            sparse_ok = True
        except Exception as e:
            logger.warning("[Hybrid] sparse retrieval failed, degrade to dense: %s", e)

        if not (dense_ok or sparse_ok):
            raise RuntimeError("both dense and sparse retrieval failed")

        fused = reciprocal_rank_fusion(dense_results, sparse_results)
        logger.info("[Hybrid] q=%s → %d fused result(s) (dense_ok=%s sparse_ok=%s)",
                    digest(query), len(fused), dense_ok, sparse_ok)
        return fused
