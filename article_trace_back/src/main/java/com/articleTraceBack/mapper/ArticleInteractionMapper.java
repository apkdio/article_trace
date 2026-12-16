package com.articleTraceBack.mapper;

import com.articleTraceBack.pojo.ArticleInteractionStats;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 点赞 / 收藏的聚合读：详情页一次取回计数与本人状态，避免 4 条小查询 */
public interface ArticleInteractionMapper {

    /** userId 为 null（匿名）时 exists 恒为 0，映射成 false */
    @Select("select " +
            "(select count(*) from article_like where article_id = #{articleId}) as likeCount, " +
            "(select count(*) from article_favorite where article_id = #{articleId}) as favoriteCount, " +
            "exists(select 1 from article_like where article_id = #{articleId} and user_id = #{userId}) as liked, " +
            "exists(select 1 from article_favorite where article_id = #{articleId} and user_id = #{userId}) as favorited")
    ArticleInteractionStats findStats(@Param("articleId") int articleId, @Param("userId") Integer userId);
}
