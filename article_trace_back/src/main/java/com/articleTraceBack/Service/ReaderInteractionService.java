package com.articleTraceBack.Service;

import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.PageBean;

import java.util.Map;

public interface ReaderInteractionService {

    /** 点赞（幂等），返回 liked 与全站 likeCount */
    Map<String, Object> like(int articleId, int userId);

    /** 取消点赞（幂等），返回 liked 与全站 likeCount */
    Map<String, Object> unlike(int articleId, int userId);

    /** 收藏（幂等），返回 favorited 与全站 favoriteCount */
    Map<String, Object> favorite(int articleId, int userId);

    /** 取消收藏（幂等），返回 favorited 与全站 favoriteCount */
    Map<String, Object> unfavorite(int articleId, int userId);

    /** 我的收藏分页（仅已发布文章，按收藏时间倒序）；search 为空不过滤，searchType 0 标题 / 1 作者 */
    PageBean<Article> findMyFavorites(int userId, int pageNum, int pageSize, String search, Integer searchType);

    /** 详情接口补充：全站计数 + 当前登录者是否已操作（匿名固定 false） */
    void fillDetailStats(Article article, Integer userId);
}
