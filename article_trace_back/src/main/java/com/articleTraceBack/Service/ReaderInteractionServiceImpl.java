package com.articleTraceBack.Service;

import com.articleTraceBack.Utils.PageUtil;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.exception.BusinessException;
import com.articleTraceBack.mapper.ArticleFavoriteMapper;
import com.articleTraceBack.mapper.ArticleLikeMapper;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.ArticleFavorite;
import com.articleTraceBack.pojo.ArticleLike;
import com.articleTraceBack.pojo.PageBean;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 读者互动：点赞 / 收藏。写直接落 MySQL（唯一索引兜住重复，撞键即幂等成功），
 * 计数实时 COUNT；收藏只记引用，不做内容快照。
 */
@Service
public class ReaderInteractionServiceImpl implements ReaderInteractionService {

    private static final int STATE_PUBLISHED = 1;
    private static final int MAX_SEARCH_KEYWORD_LENGTH = 50;

    private final ArticleMapper articleMapper;
    private final ArticleLikeMapper likeMapper;
    private final ArticleFavoriteMapper favoriteMapper;
    private final RustFsUtil rustFsUtil;

    public ReaderInteractionServiceImpl(ArticleMapper articleMapper,
                                        ArticleLikeMapper likeMapper,
                                        ArticleFavoriteMapper favoriteMapper,
                                        RustFsUtil rustFsUtil) {
        this.articleMapper = articleMapper;
        this.likeMapper = likeMapper;
        this.favoriteMapper = favoriteMapper;
        this.rustFsUtil = rustFsUtil;
    }

    @Override
    public Map<String, Object> like(int articleId, int userId) {
        requirePublished(articleId);
        try {
            likeMapper.insert(new ArticleLike(userId, articleId, LocalDateTime.now()));
        } catch (DuplicateKeyException ignored) {
            // 已点过：幂等成功
        }
        return result("liked", true, "likeCount", likeMapper.countByArticleId(articleId));
    }

    @Override
    public Map<String, Object> unlike(int articleId, int userId) {
        requirePublished(articleId);
        likeMapper.delete(new QueryWrapper<ArticleLike>()
                .eq("user_id", userId).eq("article_id", articleId));
        return result("liked", false, "likeCount", likeMapper.countByArticleId(articleId));
    }

    @Override
    public Map<String, Object> favorite(int articleId, int userId) {
        requirePublished(articleId);
        try {
            favoriteMapper.insert(new ArticleFavorite(userId, articleId, LocalDateTime.now()));
        } catch (DuplicateKeyException ignored) {
            // 已收藏过：幂等成功
        }
        return result("favorited", true, "favoriteCount", favoriteMapper.countByArticleId(articleId));
    }

    @Override
    public Map<String, Object> unfavorite(int articleId, int userId) {
        requirePublished(articleId);
        favoriteMapper.delete(new QueryWrapper<ArticleFavorite>()
                .eq("user_id", userId).eq("article_id", articleId));
        return result("favorited", false, "favoriteCount", favoriteMapper.countByArticleId(articleId));
    }

    @Override
    public PageBean<Article> findMyFavorites(int userId, int pageNum, int pageSize, String search, Integer searchType) {
        String query = normalizeSearchKeyword(search);
        String keyword = query.isEmpty() ? null : query;
        // 带词但没指定类型时按标题处理，与首页公开列表口径一致
        Integer type = keyword == null ? null : (searchType != null ? searchType : 0);
        int total = favoriteMapper.countMyFavorites(userId, keyword, type);
        if (total == 0) {
            return new PageBean<>(0, List.of());
        }
        int pageTotal = PageUtil.pageTotal(total, pageSize);
        if (pageNum > pageTotal) {
            pageNum = pageTotal;
        }
        int offset = PageUtil.offset(pageNum, pageSize);
        List<Article> items = favoriteMapper.findMyFavorites(userId, keyword, type, offset, pageSize);
        for (Article article : items) {
            if (article.getCoverImg() != null && !article.getCoverImg().isEmpty()) {
                article.setCoverImgSrc(rustFsUtil.getPciUrl(article.getCoverImg()));
                article.setCoverThumbSrc(rustFsUtil.getThumbUrl(article.getCoverImg()));
            } else {
                article.setCoverImg("");
            }
            if (article.getViews() == null) {
                article.setViews(0L);
            }
        }
        Article.hideSensitiveDetail(items);
        return new PageBean<>(total, items);
    }

    @Override
    public void fillDetailStats(Article article, Integer userId) {
        int articleId = article.getId();
        article.setLikeCount(likeMapper.countByArticleId(articleId));
        article.setFavoriteCount(favoriteMapper.countByArticleId(articleId));
        boolean liked = false;
        boolean favorited = false;
        if (userId != null) {
            liked = likeMapper.selectCount(new QueryWrapper<ArticleLike>()
                    .eq("user_id", userId).eq("article_id", articleId)) > 0;
            favorited = favoriteMapper.selectCount(new QueryWrapper<ArticleFavorite>()
                    .eq("user_id", userId).eq("article_id", articleId)) > 0;
        }
        article.setLiked(liked);
        article.setFavorited(favorited);
    }

    /** 只能操作已发布文章；不存在与未发布同一句话，不泄露未发布内容的存在 */
    private void requirePublished(int articleId) {
        Article article = articleMapper.selectById(articleId);
        if (article == null || !Integer.valueOf(STATE_PUBLISHED).equals(article.getState())) {
            throw new BusinessException("文章不存在！");
        }
    }

    private Map<String, Object> result(String flagKey, boolean flag, String countKey, long count) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put(flagKey, flag);
        data.put(countKey, count);
        return data;
    }

    /** 关键词归一化：trim + 折叠空白 + 截断，避免首尾空白影响 LIKE */
    private String normalizeSearchKeyword(String keyword) {
        if (keyword == null) {
            return "";
        }
        String q = keyword.trim().replaceAll("\\s+", " ");
        return q.length() > MAX_SEARCH_KEYWORD_LENGTH ? q.substring(0, MAX_SEARCH_KEYWORD_LENGTH) : q;
    }
}
