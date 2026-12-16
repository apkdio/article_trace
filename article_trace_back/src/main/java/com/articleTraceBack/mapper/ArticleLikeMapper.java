package com.articleTraceBack.mapper;

import com.articleTraceBack.pojo.ArticleInteractionCount;
import com.articleTraceBack.pojo.ArticleLike;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface ArticleLikeMapper extends BaseMapper<ArticleLike> {

    @Select("select count(*) from article_like where article_id = #{articleId}")
    long countByArticleId(@Param("articleId") int articleId);

    /** 批量计数（列表页预留）：只返回有点赞记录的文章 */
    @Select("<script>select article_id as articleId, count(*) as cnt from article_like where article_id in " +
            "<foreach collection='articleIds' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "group by article_id</script>")
    List<ArticleInteractionCount> countByArticleIds(@Param("articleIds") List<Integer> articleIds);
}
