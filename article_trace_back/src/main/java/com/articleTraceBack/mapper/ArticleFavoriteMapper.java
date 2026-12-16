package com.articleTraceBack.mapper;

import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.ArticleFavorite;
import com.articleTraceBack.pojo.ArticleInteractionCount;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface ArticleFavoriteMapper extends BaseMapper<ArticleFavorite> {

    @Select("select count(*) from article_favorite where article_id = #{articleId}")
    long countByArticleId(@Param("articleId") int articleId);

    /** 批量计数（列表页预留）：只返回有收藏记录的文章 */
    @Select("<script>select article_id as articleId, count(*) as cnt from article_favorite where article_id in " +
            "<foreach collection='articleIds' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "group by article_id</script>")
    List<ArticleInteractionCount> countByArticleIds(@Param("articleIds") List<Integer> articleIds);

    /** 我的收藏分页：只返回仍处于已发布状态的文章，按收藏时间倒序；search/searchType 口径同公开列表 */
    @Select("select a.id, a.title, a.cover_img, a.category_id, a.views, a.create_time, " +
            "IFNULL(c.category_name,'未分类') as categoryName, u.nickname as createUserName, f.create_time as favoriteTime " +
            "from article_favorite f " +
            "join article a on a.id = f.article_id " +
            "left join user u on u.id = a.create_user " +
            "left join category c on c.id = a.category_id " +
            "where f.user_id = #{userId} and a.state = 1 " +
            "and (#{search} is null " +
            "or (#{searchType} = 0 and a.title like concat('%',#{search},'%')) " +
            "or (#{searchType} = 1 and u.nickname like concat('%',#{search},'%'))) " +
            "order by f.create_time desc, f.id desc " +
            "limit #{offset},#{pageSize}")
    List<Article> findMyFavorites(@Param("userId") int userId, @Param("search") String search,
                                  @Param("searchType") Integer searchType,
                                  @Param("offset") int offset, @Param("pageSize") int pageSize);

    /** 我的收藏总数：与 findMyFavorites 同口径（含 a.state = 1 与关键词过滤） */
    @Select("select count(*) from article_favorite f " +
            "join article a on a.id = f.article_id " +
            "left join user u on u.id = a.create_user " +
            "where f.user_id = #{userId} and a.state = 1 " +
            "and (#{search} is null " +
            "or (#{searchType} = 0 and a.title like concat('%',#{search},'%')) " +
            "or (#{searchType} = 1 and u.nickname like concat('%',#{search},'%')))")
    int countMyFavorites(@Param("userId") int userId, @Param("search") String search,
                         @Param("searchType") Integer searchType);
}
