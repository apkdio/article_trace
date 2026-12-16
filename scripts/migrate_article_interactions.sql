-- 读者互动（点赞 / 收藏）增量建表脚本（可重复执行）
--
-- 存量库升级顺序：先执行本脚本，再发布后端。
-- 未建表直接发布后端时，文章详情会因查询 article_like / article_favorite 失败而 500。
-- 新库由根目录 article_trace.sql 全量初始化时已包含这两张表，无需再执行本脚本。
--
-- 用法：
--   mysql -u<user> -p <database> < scripts/migrate_article_interactions.sql

CREATE TABLE IF NOT EXISTS `article_like` (
  `id` int NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `user_id` int NOT NULL COMMENT '点赞人 user.id',
  `article_id` int NOT NULL COMMENT '被点赞的文章 article.id',
  `create_time` datetime NOT NULL COMMENT '点赞时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_like_user_article` (`user_id`,`article_id`),
  KEY `idx_like_article` (`article_id`),
  CONSTRAINT `fk_like_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_like_article` FOREIGN KEY (`article_id`) REFERENCES `article` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章点赞';

CREATE TABLE IF NOT EXISTS `article_favorite` (
  `id` int NOT NULL AUTO_INCREMENT COMMENT 'ID',
  `user_id` int NOT NULL COMMENT '收藏人 user.id',
  `article_id` int NOT NULL COMMENT '被收藏的文章 article.id',
  `create_time` datetime NOT NULL COMMENT '收藏时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_fav_user_article` (`user_id`,`article_id`),
  KEY `idx_fav_article` (`article_id`),
  CONSTRAINT `fk_fav_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_fav_article` FOREIGN KEY (`article_id`) REFERENCES `article` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章收藏';
