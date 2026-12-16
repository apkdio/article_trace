package com.articleTraceBack.Service;

import com.articleTraceBack.Utils.AhoCorasickUtil;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.ArticleHistoryEntry;
import com.articleTraceBack.pojo.ArticleSnapshot;
import com.articleTraceBack.pojo.Comment;
import com.articleTraceBack.pojo.PageBean;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;


public interface ArticleService {
    /** 新增或更新一篇文章；封面随本次请求一起提交。预期内的失败抛 {@code BusinessException}（带字段）。 */
    void articleAddOrUpdate(Article article, int type, MultipartFile cover, String username, ArticleSnapshot snapshot);

    /** 查同一作者是否已有同名文章（标题在作者内唯一，不同作者可同名） */
    Article findArticleByUserAndTitle(int userId, String articleTitle);
    List<AhoCorasickUtil.Match> containsSensitive(String content);
    PageBean<Article> findAllArticlesWithPage(int uid, int pageNum, int pageSize,
                                              Integer categoryId, Integer state, String search, Integer timeOrder);

    int findAllArticlesWithConditions(int uid, Integer categoryId, Integer state, String search);

    Article findArticleByIdWithEntity(int id);

    /** 轻量读取：只取 meta（对象名由 content_base + 版本拼出），不读对象存储，供保存 / 审核在入口构造快照 */
    Article findArticleMetaById(int id);

    /** 批量轻量读取（版本探针用）：只取 meta，不读正文对象 */
    List<Article> findArticleMetasByIds(List<Integer> ids);

    /** 删除已读到的文章 meta（不再回表取内容对象名）；删除失败抛 {@code BusinessException} */
    void deleteArticle(Article article);

    /** 点赞（幂等）；仅已发布文章可操作，返回 liked / likeCount */
    Map<String, Object> like(int articleId, int userId);

    /** 取消点赞（幂等）；返回 liked / likeCount */
    Map<String, Object> unlike(int articleId, int userId);

    /** 收藏（幂等）；返回 favorited / favoriteCount */
    Map<String, Object> favorite(int articleId, int userId);

    /** 取消收藏（幂等）；返回 favorited / favoriteCount */
    Map<String, Object> unfavorite(int articleId, int userId);

    /** 我的收藏分页（仅已发布文章，按收藏时间倒序）；search 为空不过滤，searchType 0 标题 / 1 作者 */
    PageBean<Article> findMyFavorites(int userId, int pageNum, int pageSize, String search, Integer searchType);

    /** 详情补充互动聚合：全站计数 + 当前登录者是否已操作（匿名固定 false） */
    void fillDetailStats(Article article, Integer userId);

    /** 新增评论；写库失败返回 false */
    boolean addComment(Comment comment);

    /** 删除评论；删掉 1 行返回 true */
    boolean deleteComment(int id);

    /** 某篇文章的评论总数 */
    int findAllCommentsCount(Integer articleId);

    /** 某篇文章的评论分页（头像补预签名地址） */
    List<Comment> findAllComments(int pageNum, int pageSize, Integer articleId);

    /** 按 id 取单条评论 */
    Comment findCommentById(int commentId);

    /** 删除封面对象；只允许删除自己文章正在引用的封面（key 由客户端传入，不可信） */
    int findAllArticlesCountInMaster(Integer categoryId,
                                     Integer state, Integer userId, String search, Integer searchType, String nickName);

    PageBean<Article> findAllArticlesInPublic(int pageNum, int pageSize, Integer categoryId,
                                              Integer state, String search,
                                              Integer searchType, String nickName);

    PageBean<Article> findAllArticlesInMaster(int pageNum, int pageSize,
                                              Integer categoryId, Integer state, Integer userId,
                                              String search, Integer searchType, String nickName, Integer timeOrder);

    /** 文章状态：0 草稿 / 1 已发布 / 2 待审核 / 3 已驳回 */
    int STATE_DRAFT = 0;
    int STATE_PUBLISHED = 1;
    int STATE_PENDING = 2;
    int STATE_REJECTED = 3;

    /** 站长角色 type */
    int ROLE_MASTER = 0;

    /** 审核文章：state=1 通过发布，state=3 驳回（必须给理由，会展示给作者）；{@code snapshot} 决定并发条件。失败抛 {@code BusinessException} */
    void updateState(int id, int state, String rejectReason, ArticleSnapshot snapshot);

    /** 判断某角色能否把文章状态从 {@code from} 流转到 {@code to}（站长可跳过审核直接发布，判断需带角色维度）。 */
    boolean canTransfer(int from, int to, int roleType);

    void addViews(String username, int articleId);

    List<Article> getViewsTop10();

    /** 时光机：已发布过的版本列表（只含发布版，不含草稿槽）；非本人文章抛 403 */
    List<ArticleHistoryEntry> listHistory(int id, int userId);

    /** 取某一版正文；不在窗口内或非本人文章时抛业务异常 / 403 */
    ArticleHistoryEntry readHistory(int id, int version, int userId);
}
