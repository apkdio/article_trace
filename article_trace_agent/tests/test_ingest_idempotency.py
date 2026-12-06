"""入库幂等（按版本跳过）的单元测试：用假向量库，不依赖 Ollama。"""
import os
import sys
import unittest
from unittest import mock

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)
sys.path.insert(0, os.path.join(ROOT, "generated"))

import article_agent_pb2 as pb

from server.service_impl import ArticleAgentServicer
from tools.vector_store import ingest_article, ingest_articles


class FakeCollection:
    """只实现入库/比对用到的 Chroma collection 子集。"""

    def __init__(self):
        self.rows = {}  # id -> {"metadata": dict, "document": str}

    def _match(self, where):
        if not where:
            return list(self.rows)
        cond = where["article_id"]
        if "$eq" in cond:
            return [i for i, r in self.rows.items() if r["metadata"].get("article_id") == cond["$eq"]]
        if "$in" in cond:
            ids = set(cond["$in"])
            return [i for i, r in self.rows.items() if r["metadata"].get("article_id") in ids]
        raise ValueError(f"unsupported where: {where!r}")

    def get(self, where=None, include=None):
        ids = self._match(where)
        return {"ids": ids, "metadatas": [self.rows[i]["metadata"] for i in ids]}

    def delete(self, where=None):
        for i in self._match(where):
            del self.rows[i]

    def count(self):
        return len(self.rows)


class FakeStore:
    def __init__(self):
        self._collection = FakeCollection()
        self.add_calls = 0
        self.added_docs = 0

    def add_documents(self, documents, ids=None):
        self.add_calls += 1
        for doc, doc_id in zip(documents, ids):
            self.added_docs += 1
            self._collection.rows[doc_id] = {
                "metadata": dict(doc.metadata),
                "document": doc.page_content,
            }


class Ctx:
    def invocation_metadata(self):
        return []

    def abort(self, code, msg):
        raise RuntimeError(msg)


class IngestIdempotencyTest(unittest.TestCase):
    def setUp(self):
        self.store = FakeStore()
        patcher = mock.patch("tools.vector_store.get_vector_store", return_value=self.store)
        patcher.start()
        self.addCleanup(patcher.stop)

    def art(self, **over):
        base = {
            "id": 1,
            "title": "标题",
            "content": "<p>正文一</p>",
            "update_time": "2026-12-06 10:00:00",
            "category_id": 1,
            "category_name": "技术",
        }
        base.update(over)
        return base

    def test_first_ingest_then_same_is_skipped(self):
        first = ingest_articles([self.art()])
        self.assertEqual((first["ingested"], first["skipped"]), (1, 0))

        second = ingest_articles([self.art()])
        self.assertEqual((second["ingested"], second["skipped"]), (0, 1))
        self.assertEqual(second["failed"], 0)
        self.assertIn("skipped=1", second["message"])

    def test_single_ingest_skips_unchanged(self):
        self.assertEqual(ingest_article(self.art())["ingested"], 1)
        again = ingest_article(self.art())
        self.assertEqual((again["status"], again["ingested"], again["skipped"]), ("ok", 0, 1))

    def test_title_change_rebuilds(self):
        ingest_articles([self.art()])
        changed = ingest_articles([self.art(title="新标题")])
        self.assertEqual((changed["ingested"], changed["skipped"]), (1, 0))

    def test_category_change_rebuilds(self):
        ingest_articles([self.art()])
        changed = ingest_articles([self.art(category_id=2, category_name="生活")])
        self.assertEqual((changed["ingested"], changed["skipped"]), (1, 0))

    def test_same_update_time_but_content_changed_rebuilds(self):
        ingest_articles([self.art()])
        changed = ingest_articles([self.art(content="<p>正文二</p>")])
        self.assertEqual((changed["ingested"], changed["skipped"]), (1, 0))

    def test_legacy_meta_without_hash_rebuilds_once(self):
        self.store._collection.rows["article-1-0"] = {
            "metadata": {
                "article_id": 1,
                "title": "标题",
                "update_time": "2026-12-06 10:00:00",
                "category_id": 1,
            },
            "document": "标题\n正文一",
        }
        rebuilt = ingest_articles([self.art()])
        self.assertEqual((rebuilt["ingested"], rebuilt["skipped"]), (1, 0))

        later = ingest_articles([self.art()])
        self.assertEqual((later["ingested"], later["skipped"]), (0, 1))

    def test_batch_mixed(self):
        ingest_articles([self.art(id=1), self.art(id=2, title="另一篇")])
        mixed = ingest_articles([
            self.art(id=1),
            self.art(id=2, title="另一篇改过"),
        ])
        self.assertEqual((mixed["ingested"], mixed["skipped"], mixed["failed"]), (1, 1, 0))

    def test_rpc_ok_when_all_skipped(self):
        ingest_articles([self.art()])
        servicer = ArticleAgentServicer()
        reply = servicer.BatchIngestArticles(
            pb.BatchIngestRequest(articles=[
                pb.Article(id=1, title="标题", content="<p>正文一</p>",
                           update_time="2026-12-06 10:00:00", category_id=1),
            ]),
            Ctx(),
        )
        self.assertTrue(reply.ok)
        self.assertEqual(reply.ingested, 0)
        self.assertIn("skipped=1", reply.message)


if __name__ == "__main__":
    unittest.main()
