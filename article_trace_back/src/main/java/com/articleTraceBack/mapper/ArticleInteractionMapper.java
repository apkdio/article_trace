package com.articleTraceBack.mapper;

import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.ArticleInteractionStats;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import com.articleTraceBack.constant.ArticleState;

/** 文章互动（点赞 / 收藏）的全部 SQL：写入、计数、详情聚合与我的收藏分页 */
public interface ArticleInteractionMapper {

    // ---- 点赞 ----

    /** 单条条件插入：仅已发布文章可点赞；返回 0 表示文章不存在或未发布 */
    @Insert("insert into article_like (user_id, article_id, create_time) " +
            "select #{userId}, #{articleId}, #{createTime} from article " +
            "where id = #{articleId} and state = " + ArticleState.PUBLISHED)
    int insertLikeIfPublished(@Param("userId") int userId, @Param("articleId") int articleId,
                              @Param("createTime") LocalDateTime createTime);

    @Delete("delete from article_like where user_id = #{userId} and article_id = #{articleId}")
    int deleteLike(@Param("userId") int userId, @Param("articleId") int articleId);

    @Select("select count(*) from article_like where article_id = #{articleId}")
    long countLikes(@Param("articleId") int articleId);

    // ---- 收藏 ----

    /** 单条条件插入：仅已发布文章可收藏；返回 0 表示文章不存在或未发布 */
    @Insert("insert into article_favorite (user_id, article_id, create_time) " +
            "select #{userId}, #{articleId}, #{createTime} from article " +
            "where id = #{articleId} and state = " + ArticleState.PUBLISHED)
    int insertFavoriteIfPublished(@Param("userId") int userId, @Param("articleId") int articleId,
                                  @Param("createTime") LocalDateTime createTime);

    @Delete("delete from article_favorite where user_id = #{userId} and article_id = #{articleId}")
    int deleteFavorite(@Param("userId") int userId, @Param("articleId") int articleId);

    @Select("select count(*) from article_favorite where article_id = #{articleId}")
    long countFavorites(@Param("articleId") int articleId);

    // ---- 详情聚合 ----

    /** userId 为 null（匿名）时 exists 恒为 0，映射成 false */
    @Select("select " +
            "(select count(*) from article_like where article_id = #{articleId}) as likeCount, " +
            "(select count(*) from article_favorite where article_id = #{articleId}) as favoriteCount, " +
            "exists(select 1 from article_like where article_id = #{articleId} and user_id = #{userId}) as liked, " +
            "exists(select 1 from article_favorite where article_id = #{articleId} and user_id = #{userId}) as favorited")
    ArticleInteractionStats findStats(@Param("articleId") int articleId, @Param("userId") Integer userId);

    // ---- 我的收藏 ----

    /** 我的收藏分页：只返回仍处于已发布状态的文章，按收藏时间倒序；search/searchType 口径同公开列表；自带全站计数，不填当前用户状态 */
    @Select("select a.id, a.title, a.cover_img, a.category_id, a.views, a.create_time, " +
            "IFNULL(c.category_name,'未分类') as categoryName, u.nickname as createUserName, f.create_time as favoriteTime, " +
            "(select count(*) from article_like l where l.article_id = a.id) as likeCount, " +
            "(select count(*) from article_favorite af where af.article_id = a.id) as favoriteCount " +
            "from article_favorite f " +
            "join article a on a.id = f.article_id " +
            "left join user u on u.id = a.create_user " +
            "left join category c on c.id = a.category_id " +
            "where f.user_id = #{userId} and a.state = " + ArticleState.PUBLISHED + " " +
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
            "where f.user_id = #{userId} and a.state = " + ArticleState.PUBLISHED + " " +
            "and (#{search} is null " +
            "or (#{searchType} = 0 and a.title like concat('%',#{search},'%')) " +
            "or (#{searchType} = 1 and u.nickname like concat('%',#{search},'%')))")
    int countMyFavorites(@Param("userId") int userId, @Param("search") String search,
                         @Param("searchType") Integer searchType);
}
