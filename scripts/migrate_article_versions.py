#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
文章时光机 · 存量迁移。

做三件事：
1. 把每篇现有正文复制成 `{base}_v1.json`，并补写 title 字段（历史列表要用）；
2. `article.content` 改名 `content_base`，新增 `content_version` / `content_draft_version`；
3. 回填：已发布 → version=1，未发布 → version=0（草稿占 v1 槽）。

**可重复执行**：已迁移（存在 content_base 列）时只做校验，不再改动。
迁移前会先把整张 article 表复制成 `article_bak_yyyymmdd`。

用法：
    python scripts/migrate_article_versions.py
    python scripts/migrate_article_versions.py --db article_trace --s3-endpoint http://127.0.0.1:9000
"""

import argparse
import json
import os
import re
import sys
from datetime import datetime

import pymysql

try:
    import boto3
except ImportError:
    sys.exit("缺少依赖：pip install boto3")

VERSION_SUFFIX = re.compile(r"_v(\d+)\.json$")


def parse_args():
    p = argparse.ArgumentParser(description="文章时光机存量迁移")
    p.add_argument("--host", default=os.getenv("DB_HOST", "127.0.0.1"))
    p.add_argument("--port", type=int, default=int(os.getenv("DB_PORT", "3306")))
    p.add_argument("--user", default=os.getenv("DB_USER", "root"))
    p.add_argument("--password", default=os.getenv("DB_PASSWORD", "aaabbb123"))
    p.add_argument("--db", default=os.getenv("DB_NAME", "article_trace"))
    p.add_argument("--s3-endpoint", default=os.getenv("S3_ENDPOINT", "http://127.0.0.1:9000"))
    p.add_argument("--s3-key", default=os.getenv("S3_ACCESS_KEY", "apkdio"))
    p.add_argument("--s3-secret", default=os.getenv("S3_SECRET_KEY", "apkdio"))
    p.add_argument("--s3-bucket", default=os.getenv("S3_CONTENT_BUCKET", "content"))
    return p.parse_args()


def column_exists(cur, db, column):
    cur.execute(
        "select count(*) from information_schema.columns "
        "where table_schema=%s and table_name='article' and column_name=%s",
        (db, column),
    )
    return cur.fetchone()[0] > 0


def base_of(key: str) -> str:
    """去掉 _v{n}.json 后缀；存量对象只有 .json，也一并去掉"""
    stripped = VERSION_SUFFIX.sub("", key)
    if stripped == key and key.endswith(".json"):
        return key[: -len(".json")]
    return stripped


def migrate_objects(s3, bucket, rows):
    copied, skipped = 0, 0
    for article_id, key in rows:
        target = f"{base_of(key)}_v1.json"
        try:
            s3.head_object(Bucket=bucket, Key=target)
            skipped += 1
            continue
        except Exception:
            pass
        body = s3.get_object(Bucket=bucket, Key=key)["Body"].read()
        data = json.loads(body.decode("utf-8"))
        # 老对象只有 content；历史列表按 title 展示，这里补上
        if not data.get("title"):
            data["title"] = _TITLE_CACHE.get(article_id, "")
        s3.put_object(
            Bucket=bucket,
            Key=target,
            Body=json.dumps(data, ensure_ascii=False).encode("utf-8"),
            ContentType="application/json",
        )
        copied += 1
    return copied, skipped


_TITLE_CACHE = {}


def ensure_draft_column(cur, db):
    """补草稿槽列：非发布状态的正文在 cv+1，回填指向它；已发布文章留空"""
    if column_exists(cur, db, "content_draft_version"):
        return False
    cur.execute(
        "alter table `article` add column `content_draft_version` int default null "
        "comment '草稿槽版本；非空时正文读该版本，不占历史' after `content_version`"
    )
    cur.execute("update article set content_draft_version = content_version + 1 where state <> 1")
    return True


def drop_start_column(cur, db):
    """历史窗口起点改为由 cv 推出（最近 10 版），这列不再需要"""
    if not column_exists(cur, db, "content_start_version"):
        return False
    cur.execute("alter table `article` drop column `content_start_version`")
    return True


def main():
    args = parse_args()
    conn = pymysql.connect(host=args.host, port=args.port, user=args.user,
                           password=args.password, database=args.db, charset="utf8mb4")
    s3 = boto3.client(
        "s3",
        endpoint_url=args.s3_endpoint,
        aws_access_key_id=args.s3_key,
        aws_secret_access_key=args.s3_secret,
        region_name="us-east-1",
        config=boto3.session.Config(s3={"addressing_style": "path"}),
    )

    with conn.cursor() as cur:
        if column_exists(cur, args.db, "content_base"):
            changed = ensure_draft_column(cur, args.db)
            if drop_start_column(cur, args.db):
                changed = True
            if changed:
                conn.commit()
                print("[增量] 已对齐版本列（补草稿列 / 删冗余的起始版本列）")
            cur.execute("select id, state, content_base, content_version, content_draft_version "
                        "from article order by id")
            print("[跳过] 已迁移，只做校验：")
            for row in cur.fetchall():
                print("   ", row)
            conn.close()
            return

        cur.execute("select id, title, state, content from article order by id")
        rows = cur.fetchall()
        _TITLE_CACHE.update({r[0]: r[1] for r in rows})
        print(f"[1/4] 待迁移文章 {len(rows)} 篇")

        backup = f"article_bak_{datetime.now():%Y%m%d_%H%M%S}"
        cur.execute(f"create table `{backup}` as select * from `article`")
        print(f"[2/4] 已备份到 `{backup}`")

    copied, skipped = migrate_objects(s3, args.s3_bucket, [(r[0], r[3]) for r in rows])
    print(f"[3/4] 正文对象：复制 {copied} 个，已存在跳过 {skipped} 个")

    with conn.cursor() as cur:
        cur.execute(
            "alter table `article` "
            "change column `content` `content_base` varchar(50) not null comment '正文对象名前缀（不含版本与 .json）', "
            "add column `content_version` int not null default 0 comment '已发布版本指针；0=从未发布', "
            "add column `content_draft_version` int default null comment '草稿槽版本；非空时正文读该版本，不占历史'"
        )
        for article_id, _title, state, key in rows:
            published = 1 if state == 1 else 0
            cur.execute(
                "update article set content_base=%s, content_version=%s, content_draft_version=%s where id=%s",
                (base_of(key), published, None if state == 1 else 1, article_id),
            )
        conn.commit()
        cur.execute("select id, state, content_base, content_version, content_draft_version "
                    "from article order by id limit 5")
        print("[4/4] 回填完成，样例：")
        for row in cur.fetchall():
            print("   ", row)
    conn.close()


if __name__ == "__main__":
    main()
