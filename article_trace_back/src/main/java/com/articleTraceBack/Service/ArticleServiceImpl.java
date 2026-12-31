package com.articleTraceBack.Service;

import com.articleTraceBack.Utils.CurrentUser;

import com.articleTraceBack.Utils.AhoCorasickUtil;
import com.articleTraceBack.Utils.ArticleContentKeys;
import com.articleTraceBack.exception.ForbiddenException;
import com.articleTraceBack.exception.ArticleConcurrentEditException;
import com.articleTraceBack.exception.BodyImageLimitException;
import com.articleTraceBack.Utils.BodyImageLimits;
import com.articleTraceBack.exception.BusinessException;
import com.articleTraceBack.Utils.FileCheckUtil;
import com.articleTraceBack.Utils.PageUtil;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.config.SensitiveWordHolder;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.articleTraceBack.constant.RedisKeys;
import com.articleTraceBack.Utils.RichTextCleaner;
import com.articleTraceBack.Utils.TextExtractor;
import com.articleTraceBack.Utils.TextNormalizer;
import com.articleTraceBack.mapper.ArticleInteractionMapper;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.mapper.CommentMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.ArticleHistoryEntry;
import com.articleTraceBack.pojo.ArticleInteractionStats;
import com.articleTraceBack.pojo.ArticleSnapshot;
import com.articleTraceBack.pojo.Comment;
import com.articleTraceBack.pojo.PageBean;
import com.articleTraceBack.Service.Support.AgentRecall;
import com.articleTraceBack.Service.Support.ArticleWriteLock;
import com.articleTraceBack.rpc.gen.MatchedArticle;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import io.micrometer.common.util.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import com.articleTraceBack.constant.ArticleState;
import com.articleTraceBack.constant.ReasonLimits;
import com.articleTraceBack.constant.ContentLimits;

@Slf4j
@Service
public class ArticleServiceImpl implements ArticleService {

    /** 热门文章缓存的 JSON 编解码器（线程安全，可复用） */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final ArticleMapper articleMapper;
    private final ArticleInteractionMapper interactionMapper;
    private final CommentMapper commentMapper;
    private final RustFsUtil rustFsUtil;
    private final SensitiveWordHolder sensitiveWordHolder;
    private final AgentRecall agentRecall;
    private final ArticleWriteLock articleWriteLock;
    @Qualifier("stringRedisTemplateArticle")
    private final StringRedisTemplate stringRedisTemplateArticle;
    @Value("${spring.data.redis.viewKey:" + RedisKeys.VIEW_KEY_DEFAULT + "}")
    private String ARTICLE_PENDING_VIEWS_KEY;
    @Value("${rpc.agent.sync.ingestKey:" + RedisKeys.AGENT_INGEST_SET + "}")
    private String AGENT_INGEST_KEY;
    @Value("${rpc.agent.sync.deleteKey:" + RedisKeys.AGENT_DELETE_SET + "}")
    private String AGENT_DELETE_KEY;

    private static final long HOT_ARTICLES_TTL_MINUTES = 5;

    /** 公开列表的检索模式：混合召回 / 标题匹配 */
    private static final String MODE_HYBRID = "hybrid";
    private static final String MODE_TITLE = "title";


    public ArticleServiceImpl(ArticleMapper articleMapper, ArticleInteractionMapper interactionMapper,
                              CommentMapper commentMapper, RustFsUtil rustFsUtil,
                              @Qualifier("stringRedisTemplateArticle") StringRedisTemplate stringRedisTemplateArticle,
                              SensitiveWordHolder sensitiveWordHolder, AgentRecall agentRecall,
                              ArticleWriteLock articleWriteLock) {
        this.sensitiveWordHolder = sensitiveWordHolder;
        this.articleMapper = articleMapper;
        this.interactionMapper = interactionMapper;
        this.commentMapper = commentMapper;
        this.rustFsUtil = rustFsUtil;
        this.stringRedisTemplateArticle = stringRedisTemplateArticle;
        this.agentRecall = agentRecall;
        this.articleWriteLock = articleWriteLock;
    }
    @Override
    public List<AhoCorasickUtil.Match> containsSensitive(String content) {
        // 先归一化：AC 逐字符匹配，插空格 / 全角 / 零宽字符都能绕过；只压副本，落库原文不动
        // 每次现取：词表热更新后替换的是 holder 里的引用
        return sensitiveWordHolder.get().search(TextNormalizer.forMatch(content));
    }
    @Override
    public void articleAddOrUpdate(Article article, int type, MultipartFile cover, String username,
                                   ArticleSnapshot snapshot) {
        // 富文本落库前按白名单清洗：正文会被前端 v-html 直接渲染，脏 HTML 就是存储型 XSS。
        // 放在这里而不是 Controller，是因为这是唯一的写库点，谁调用都绕不过去。
        article.setContent(RichTextCleaner.cleanToSafeHtml(article.getContent()));
        // 图片限额放在清洗之后：清洗已剔除非位图 data:，且这里是所有保存路径的唯一入口
        String imageLimitError = BodyImageLimits.check(article.getContent());
        if (imageLimitError != null) {
            throw new BodyImageLimitException(imageLimitError);
        }
        // 驳回理由只能由审核动作写入：作者保存时一律清空（重新提交后旧理由就过期了，
        // 同时挡住请求体里夹带 rejectReason 的注入）
        article.setRejectReason(null);
        // 更新必须带入口快照；没有版本号就无法判断「我改的是不是读到的那一版」
        if (type == 1 && (snapshot == null || snapshot.version() == null)) {
            throw new BusinessException("error", "保存参数缺失，请刷新后重试");
        }

        String lockToken = type == 1 ? acquireArticleWriteLock(article, snapshot) : null;
        try {
            persistArticle(article, type, cover, username, snapshot);
        } finally {
            if (lockToken != null) {
                articleWriteLock.release(article.getId(), lockToken);
            }
        }
    }

    /** 写对象存储与数据库；更新路径由调用方先持有文章写锁并校验快照版本。 */
    private void persistArticle(Article article, int type, MultipartFile cover, String username,
                                ArticleSnapshot snapshot) {
        // 0为新增，1为更新
        Map<String, Object> content = new HashMap<>();
        content.put("content", article.getContent());
        // 历史列表按 title 展示版本，正文对象里一并存下
        content.put("title", article.getTitle());
        long timeStamp = System.currentTimeMillis();

        // 正文对象名 = base + _v{版本}.json。base 新增时生成一次；版本只在发布时前移，
        // 未发布时始终写同一个草稿槽，反复保存只是覆盖
        String currentContentKey = snapshot == null ? null : snapshot.contentKey();
        String contentBase;
        String fileName;
        // 本次写入的版本槽：新增从 v1 起；更新时已发布落下一版，未发布沿用草稿槽
        int contentSlot = 0;
        if (type == 0) {
            contentBase = timeStamp + "-" + article.getCreateUser() + "-"
                    + UUID.randomUUID().toString().substring(0, 8);
            contentSlot = -1;
            fileName = ArticleContentKeys.key(contentBase, contentSlot);
            article.setContentBase(contentBase);
            if (Objects.equals(article.getState(), ArticleState.PUBLISHED)) {
                // 新增即发布（站长直接发布）时，v1 就是发布版本
                article.setContentVersion(1);
            } else {
                article.setContentDraftVersion(contentSlot);
            }
        } else {
            contentBase = ArticleContentKeys.baseOf(currentContentKey);
            int currentVersion = ArticleContentKeys.versionOf(currentContentKey);
            // 已发布的当前对象是发布版，保存落进下一版；未发布的当前对象就是草稿槽，原地覆盖
            if (snapshot != null) {
                contentSlot = Objects.equals(snapshot.state(), ArticleState.PUBLISHED)
                        ? currentVersion + 1 : currentVersion;
            }
            fileName = ArticleContentKeys.key(contentBase, contentSlot);
        }

        String oldImgName = snapshot == null ? null : snapshot.coverKey();
        // 覆盖草稿槽时对象名不变：写库失败也不能删它，否则库会指向一个已被删掉的对象
        boolean overwroteDraft = Objects.equals(fileName, currentContentKey);

        // ---- 封面：有文件就上传新图，没有文件则只接受「清空」或「保持原值」----
        String newCoverKey = null;
        if (cover != null && !cover.isEmpty()) {
            newCoverKey = uploadCoverObject(cover, article.getCreateUser(), username);
            article.setCoverImg(newCoverKey);
        } else {
            // 客户端传来的 coverImg 不可信：只有明确传空串才表示「删除封面」，
            // null 或任何其它取值一律回退为库中原值，避免文章引用了别人的对象。
            String requested = article.getCoverImg();
            String current = oldImgName == null ? "" : oldImgName;
            article.setCoverImg(requested != null && requested.isBlank() ? "" : current);
        }

        if (type == 0) {
            if (!rustFsUtil.upload(content, "json", fileName)) {
                // 正文没传上去，回收刚上传的封面
                if (newCoverKey != null) {
                    rustFsUtil.delete(newCoverKey, "image");
                }
                throw new BusinessException("error", "正文上传失败，请稍后重试");
            }
            article.setCreateTime(LocalDateTime.now());
        } else {
            if (!rustFsUtil.upload(content, "json", fileName)) {
                if (newCoverKey != null) {
                    rustFsUtil.delete(newCoverKey, "image");
                }
                throw new BusinessException("error", "正文上传失败，请稍后重试");
            }
            article.setUpdateTime(LocalDateTime.now());
        }
        // 覆盖同一个草稿槽时缓存里还是上一份正文，不清掉会读到旧内容
        rustFsUtil.evictContentCache(fileName);

        // 写库必须在对象落盘之后：写库可能因标题唯一索引冲突等原因失败，
        // 若先写库、再上传失败，DB 会指向一个不存在的对象，正文永久变空且不可逆。
        boolean saved;
        try {
            if (type == 0) {
                saved = articleMapper.insertOrUpdate(article);
            } else {
                // 版本号是唯一的并发判据：保存、审核都自增，任何「基于旧快照」的写入都会落空。
                // 对象名与状态不再单独参与——它们各自都有不单调的情况（正文被审核动不了、状态可回到原值）
                UpdateWrapper<Article> cas = new UpdateWrapper<>();
                if (snapshot != null) {
                    cas.eq("id", article.getId()).eq("version", snapshot.version());
                }
                cas.setSql("version = version + 1");
                if (Objects.equals(article.getState(), ArticleState.PUBLISHED)) {
                    // 保存即发布（站长直接发布草稿 / 保留已发布状态改稿）：草稿槽升级为发布版本
                    cas.setSql("content_version = content_version + 1");
                    cas.set("content_draft_version", null);
                } else {
                    // 草稿只有一份：首次保存分配 cv+1，之后原地覆盖同一个槽
                    cas.set("content_draft_version", contentSlot);
                }
                // 显式清掉旧驳回理由：实体里是 null（MyBatis-Plus 会跳过 null 字段），必须靠 wrapper 的 set
                cas.set("reject_reason", null);
                saved = articleMapper.update(article, cas) == 1;
                if (!saved && articleMapper.selectById(article.getId()) != null) {
                    // 0 行且文章还在 = 别人先改了：交给下面的 catch 回收本次上传，并给出明确提示
                    throw new ArticleConcurrentEditException("这篇文章刚被改过，请刷新页面后重新提交");
                }
            }
        } catch (DuplicateKeyException e) {
            // 标题在作者内唯一：查重与写入之间被并发抢先，唯一索引兜底后转成字段错误
            discardUploadedContent(fileName, overwroteDraft);
            if (newCoverKey != null) {
                rustFsUtil.delete(newCoverKey, "image");
            }
            throw new BusinessException("title", "你已写过同名文章！");
        } catch (Exception e) {
            // 写库失败：只回收本次新写的对象；覆盖草稿槽时对象就是库里正在用的那个，不能删
            discardUploadedContent(fileName, overwroteDraft);
            if (newCoverKey != null) {
                rustFsUtil.delete(newCoverKey, "image");
            }
            throw e;
        }
        if (!saved) {
            // 没写成功（更新时文章已被并发删除）：同样回收新文件
            discardUploadedContent(fileName, overwroteDraft);
            if (newCoverKey != null) {
                rustFsUtil.delete(newCoverKey, "image");
            }
            throw new BusinessException("error", "文章已不存在，请刷新后重试");
        }

        // 更新的旧正文一律不删：要么已被同名草稿槽覆盖，要么就是当前发布版，要留给时光机
        if (type != 0) {
            // 换图或删图（新旧不一致）时，旧封面已无人引用；旧值为 NULL / 空串时无需清理
            if (oldImgName != null && !oldImgName.isEmpty()
                    && !Objects.equals(oldImgName, article.getCoverImg())
                    && !rustFsUtil.delete(oldImgName, "image")) {
                log.warn("delete old cover failed: articleId={}, key={}", article.getId(), oldImgName);
            }
        }

        // Agent侧
        // 保存成功后标记待同步：已发布 → 待入库，非发布 → 待删除（避免草稿被检索）
        if (article.getState() != null && article.getState() == ArticleState.PUBLISHED) {
            markIngestPending(article.getId());
        } else {
            markDeletePending(article.getId());
        }
    }

    /**
     * 更新文章前占短锁并确认快照仍是当前版本：抢不到锁或版本已变都直接拒绝，
     * 不进入上传/写库/清理流程，避免旧快照覆盖或删除赢家的正文对象。
     */
    private String acquireArticleWriteLock(Article article, ArticleSnapshot snapshot) {
        if (article.getId() == null) {
            throw new BusinessException("error", "保存参数缺失，请刷新后重试");
        }
        int articleId = article.getId();
        String token = articleWriteLock.tryAcquire(articleId);
        if (token == null) {
            throw new ArticleConcurrentEditException("文章正在保存中，请稍后重试");
        }
        try {
            Article latest = articleMapper.selectById(articleId);
            if (latest == null) {
                throw new BusinessException("error", "文章已不存在，请刷新后重试");
            }
            if (!Objects.equals(latest.getVersion(), snapshot.version())) {
                throw new ArticleConcurrentEditException("这篇文章刚被改过，请刷新页面后重新提交");
            }
            return token;
        } catch (RuntimeException e) {
            articleWriteLock.release(articleId, token);
            throw e;
        }
    }

    @Override
    public Article findArticleByUserAndTitle(int userId, String articleTitle) {
        QueryWrapper<Article> queryWrapper = new QueryWrapper<>();
        // 标题在「同一作者」内唯一（uk_user_title），不同作者可以同名
        queryWrapper.eq("create_user", userId).eq("title", articleTitle).last("limit 1");
        return articleMapper.selectOne(queryWrapper);
    }

    @Override
    public PageBean<Article> findAllArticlesWithPage(int uid, int pageNum, int pageSize,
                                                     Integer categoryId, Integer state, String search,
                                                     Integer timeOrder) {
        PageBean<Article> pageBean = new PageBean<>();
        int offset = PageUtil.offset(pageNum, pageSize);
        List<Article> allArticles = articleMapper.allArticles(uid, pageNum, pageSize, categoryId, state, offset, search, timeOrder);
        fillFullContentAndCover(allArticles);
        // 这是作者看自己的列表，命中词不能给
        Article.hideSensitiveDetail(allArticles);
        pageBean.setItems(allArticles);
        return pageBean;
    }

    @Override
    public int findAllArticlesWithConditions(int uid, Integer categoryId, Integer state, String search) {
        return articleMapper.findAllArticlesWithConditions(uid, categoryId, state, search);
    }

    @Override
    public Article findArticleMetaById(int id) {
        // 轻量读：正文对象名由 content_base + 版本拼出、不读 RustFS，供保存 / 审核在入口构造快照
        Article article = articleMapper.selectById(id);
        if (article != null) {
            Article.hideSensitiveDetail(List.of(article));
        }
        return article;
    }

    @Override
    public List<Article> findArticleMetasByIds(List<Integer> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<Article> articles = articleMapper.selectByIds(ids);
        Article.hideSensitiveDetail(articles);
        return articles;
    }

    @Override
    public Article findArticleByIdWithEntity(int id) {
        Article article = articleMapper.findArticleById(id);
        if (article == null) {
            return null;
        }
        // 该实体既服务详情页也服务内部校验，但调用方都不需要「命中违禁词」这两个字段，
        // 一律清掉——详情接口对所有人开放，不能从这里反推词库
        Article.hideSensitiveDetail(List.of(article));
        fillFullContentAndCover(List.of(article));
        return article;
    }

    @Override
    public void deleteArticle(int id) {
        // 以库中最新记录为准：按入口版本 CAS 删行，并发保存（version+1）就重读重试，
        // 保证随后清理的是最后一次保存写入的对象名，而不是调用方早先读到的旧快照
        Article article = articleMapper.selectById(id);
        if (article == null) {
            throw new BusinessException("error", "未找到文章!");
        }
        boolean deleted = false;
        for (int attempt = 0; attempt < 5; attempt++) {
            if (article == null) {
                throw new BusinessException("error", "删除失败，请稍后重试");
            }
            QueryWrapper<Article> where = new QueryWrapper<>();
            where.eq("id", id).eq("version", article.getVersion());
            if (articleMapper.delete(where) == 1) {
                deleted = true;
                break;
            }
            article = articleMapper.selectById(id);
        }
        if (!deleted) {
            throw new BusinessException("error", "删除失败，请稍后重试");
        }
        // 先删库行再删对象：反过来的话 DB 删除失败会留下指向已删对象的行，正文永久变空且不可逆。
        // 这边删对象失败只是孤儿文件，不影响可用性
        rustFsUtil.delete(article.getCoverImg(), "image");
        // 草稿槽与发布版是两个对象，两个都要删
        if (article.getContentDraftVersion() != null) {
            rustFsUtil.delete(ArticleContentKeys.key(article.getContentBase(), article.getContentDraftVersion()), "json");
        }
        if (article.getContentVersion() != null && article.getContentVersion() > 0) {
            rustFsUtil.delete(ArticleContentKeys.key(article.getContentBase(), article.getContentVersion()), "json");
        }
        stringRedisTemplateArticle.opsForHash().delete(ARTICLE_PENDING_VIEWS_KEY, String.valueOf(id));
        // 标记待删除：由定时任务统一从 agent 移除索引
        markDeletePending(id);
    }

    // ---- 读者互动：点赞 / 收藏（唯一索引兜住重复，计数实时 COUNT，收藏只记引用）----

    @Override
    public Map<String, Object> like(int articleId, int userId) {
        try {
            if (interactionMapper.insertLikeIfPublished(userId, articleId, LocalDateTime.now()) == 0) {
                throw new BusinessException("文章不存在！");
            }
        } catch (DuplicateKeyException ignored) {
            // 已点过：幂等成功
        } catch (DataIntegrityViolationException e) {
            // 条件插入与并发删文擦肩而过（外键失败）时按文章不存在处理，不暴露 500
            throw new BusinessException("文章不存在！");
        }
        return interactionResult("liked", true, "likeCount", interactionMapper.countLikes(articleId));
    }

    @Override
    public Map<String, Object> unlike(int articleId, int userId) {
        requirePublishedArticle(articleId);
        interactionMapper.deleteLike(userId, articleId);
        return interactionResult("liked", false, "likeCount", interactionMapper.countLikes(articleId));
    }

    @Override
    public Map<String, Object> favorite(int articleId, int userId) {
        try {
            if (interactionMapper.insertFavoriteIfPublished(userId, articleId, LocalDateTime.now()) == 0) {
                throw new BusinessException("文章不存在！");
            }
        } catch (DuplicateKeyException ignored) {
            // 已收藏过：幂等成功
        } catch (DataIntegrityViolationException e) {
            // 条件插入与并发删文擦肩而过（外键失败）时按文章不存在处理，不暴露 500
            throw new BusinessException("文章不存在！");
        }
        return interactionResult("favorited", true, "favoriteCount", interactionMapper.countFavorites(articleId));
    }

    @Override
    public Map<String, Object> unfavorite(int articleId, int userId) {
        requirePublishedArticle(articleId);
        interactionMapper.deleteFavorite(userId, articleId);
        return interactionResult("favorited", false, "favoriteCount", interactionMapper.countFavorites(articleId));
    }

    @Override
    public PageBean<Article> findMyFavorites(int userId, int pageNum, int pageSize, String search, Integer searchType) {
        String query = normalizeSearchKeyword(search);
        String keyword = query.isEmpty() ? null : query;
        // 带词但没指定类型时按标题处理，与首页公开列表口径一致
        Integer type = keyword == null ? null : (searchType != null ? searchType : 0);
        int total = interactionMapper.countMyFavorites(userId, keyword, type);
        if (total == 0) {
            return new PageBean<>(0, List.of());
        }
        int pageTotal = PageUtil.pageTotal(total, pageSize);
        if (pageNum > pageTotal) {
            pageNum = pageTotal;
        }
        int offset = PageUtil.offset(pageNum, pageSize);
        List<Article> items = interactionMapper.findMyFavorites(userId, keyword, type, offset, pageSize);
        for (Article article : items) {
            fillCoverUrls(article);
            if (article.getViews() == null) {
                article.setViews(0L);
            }
        }
        Article.hideSensitiveDetail(items);
        return new PageBean<>(total, items);
    }

    @Override
    public void fillDetailStats(Article article, Integer userId) {
        ArticleInteractionStats stats = interactionMapper.findStats(article.getId(), userId);
        article.setLikeCount(stats.getLikeCount());
        article.setFavoriteCount(stats.getFavoriteCount());
        article.setLiked(Boolean.TRUE.equals(stats.getLiked()));
        article.setFavorited(Boolean.TRUE.equals(stats.getFavorited()));
    }

    /** 只能操作已发布文章；不存在与未发布同一句话，不泄露未发布内容的存在 */
    private void requirePublishedArticle(int articleId) {
        Article article = articleMapper.selectById(articleId);
        if (article == null || !Integer.valueOf(ArticleState.PUBLISHED).equals(article.getState())) {
            throw new BusinessException("文章不存在！");
        }
    }

    private Map<String, Object> interactionResult(String flagKey, boolean flag, String countKey, long count) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put(flagKey, flag);
        data.put(countKey, count);
        return data;
    }

    /** 上传封面对象并返回对象名；文件不合法或上传失败都抛 {@code BusinessException}（带字段）。 */
    private String uploadCoverObject(MultipartFile cover, Integer userId, String username) {
        if (!FileCheckUtil.isAcceptableImage(cover)) {
            log.warn("reject cover upload: unacceptable image, user={}, name={}, contentType={}",
                    username, cover.getOriginalFilename(), cover.getContentType());
            throw new BusinessException("cover", "封面图片格式不支持（仅 JPG / PNG / GIF / WebP / BMP）");
        }
        // 与正文同一口径：用用户 id 而非 username（username 允许含 /，会被对象存储当成目录分隔符），
        // 并带随机后缀——只靠毫秒时间戳，同一毫秒的两次保存会撞同一个对象名
        String fileName = System.currentTimeMillis() + "-" + userId + "-"
                + UUID.randomUUID().toString().substring(0, 8) + FileCheckUtil.extensionOf(cover);
        if (!rustFsUtil.upload(cover, "image", fileName)) {
            throw new BusinessException("error", "封面上传失败，请稍后重试");
        }
        return fileName;
    }

    /** 写库失败时回收本次写的正文；覆盖草稿槽时对象与库里正在用的是同一个，删了正文就没了 */
    private void discardUploadedContent(String fileName, boolean overwroteDraft) {
        if (overwroteDraft) {
            return;
        }
        rustFsUtil.evictContentCache(fileName);
        rustFsUtil.delete(fileName, "json");
    }

    /** 从对象存储取正文并做白名单清洗，用于覆盖修复前遗留的历史数据（正文会经 {@code v-html} 直接渲染）。 */
    private String readCleanContent(String fileKey) {
        return RichTextCleaner.cleanToSafeHtml(rustFsUtil.getContent(fileKey));
    }

    /** 批量回填完整正文与封面；详情传单元素列表即可复用同一实现。 */
    private void fillFullContentAndCover(List<Article> articles) {
        for (Article article : articles) {
            article.setContent(readCleanContent(ArticleContentKeys.key(article)));
            fillCoverUrls(article);
        }
    }

    /** 封面为空时统一置空串；预签名与缩略图地址在此统一生成。 */
    private void fillCoverUrls(Article article) {
        String cover = article.getCoverImg();
        if (cover != null && !cover.isEmpty()) {
            article.setCoverImgSrc(rustFsUtil.getPciUrl(cover));
            article.setCoverThumbSrc(rustFsUtil.getThumbUrl(cover));
        } else {
            article.setCoverImg("");
        }
    }

    @Override
    public int findAllArticlesCountInMaster(Integer categoryId, Integer state, Integer userId, String search, Integer searchType, String nickName) {
        return articleMapper.findAllArticlesCountInMaster(categoryId, state, userId, search, searchType, nickName);
    }

    @Override
    public PageBean<Article> findAllArticlesInPublic(int pageNum, int pageSize, Integer categoryId,
                                                     Integer state, String search, Integer searchType, String nickName) {
        String query = normalizeSearchKeyword(search);
        // 带词但没指定类型时按标题处理：否则 SQL 的 searchType 为 null 会把整页放过去、等于没搜
        Integer type = searchType != null ? searchType : (query.isEmpty() ? null : 0);
        // 只有「按标题且没有作者过滤」才走召回：作者页与昵称检索保持 SQL
        boolean recallEligible = !query.isEmpty() && nickName == null && Objects.equals(type, 0);
        if (!recallEligible) {
            return queryPublicArticles(pageNum, pageSize, categoryId, state, query, type, nickName);
        }
        List<MatchedArticle> hits = agentRecall.recall(query, categoryId);
        if (hits != null) {
            return fromRecall(hits, pageNum, pageSize, categoryId);
        }
        PageBean<Article> fallback = queryPublicArticles(pageNum, pageSize, categoryId, state, query, type, nickName);
        fallback.setMode(MODE_TITLE);
        return fallback;
    }

    /** 无关键词、作者检索或召回不可用时的 SQL 列表；total 与页码收敛都在这里算 */
    private PageBean<Article> queryPublicArticles(int pageNum, int pageSize, Integer categoryId, Integer state,
                                                  String search, Integer searchType, String nickName) {
        int total = articleMapper.findAllArticlesCountInPublic(categoryId, state, search, searchType, nickName);
        if (total == 0) {
            return new PageBean<>(0, List.of());
        }
        int pageTotal = PageUtil.pageTotal(total, pageSize);
        if (pageNum > pageTotal) {
            pageNum = pageTotal;
        }
        int offset = PageUtil.offset(pageNum, pageSize);
        List<Article> allArticles = articleMapper.findAllArticlesInPublic
                (pageNum, pageSize, categoryId, state, offset, search, searchType, nickName);
        fillPublicFields(allArticles, true);
        // 公开列表同理：命中词只给审核方
        Article.hideSensitiveDetail(allArticles);
        PageBean<Article> pageBean = new PageBean<>();
        pageBean.setTotal(total);
        pageBean.setItems(allArticles);
        return pageBean;
    }

    /** 召回结果回表：只取已发布文章，按召回顺序重排，分页在内存里做 */
    private PageBean<Article> fromRecall(List<MatchedArticle> hits, int pageNum, int pageSize, Integer categoryId) {
        Map<Integer, MatchedArticle> hitById = new LinkedHashMap<>();
        for (MatchedArticle hit : hits) {
            int id = (int) hit.getId();
            if (id > 0) {
                hitById.putIfAbsent(id, hit);
            }
        }
        if (hitById.isEmpty()) {
            PageBean<Article> empty = new PageBean<>(0, List.of());
            empty.setMode(MODE_HYBRID);
            return empty;
        }
        Map<Integer, Article> rowById = new HashMap<>();
        for (Article row : articleMapper.findPublishedSummariesByIds(new ArrayList<>(hitById.keySet()))) {
            // 索引可能落后于库：分类条件回表再兜一次
            if (categoryId != null && !Objects.equals(row.getCategoryId(), categoryId)) {
                continue;
            }
            rowById.put(row.getId(), row);
        }
        List<Article> ordered = new ArrayList<>(rowById.size());
        for (Map.Entry<Integer, MatchedArticle> entry : hitById.entrySet()) {
            Article row = rowById.get(entry.getKey());
            if (row == null) {
                continue;
            }
            String snippet = entry.getValue().getSnippet();
            row.setContent(snippet.trim());
            ordered.add(row);
        }
        // 摘要直接用召回片段，不再读对象存储；封面仍走预签名
        fillPublicFields(ordered, false);
        Article.hideSensitiveDetail(ordered);
        PageBean<Article> pageBean = new PageBean<>();
        pageBean.setMode(MODE_HYBRID);
        pageBean.setTotal(ordered.size());
        pageBean.setItems(slice(ordered, pageNum, pageSize));
        return pageBean;
    }

    private List<Article> slice(List<Article> articles, int pageNum, int pageSize) {
        int from = Math.min(PageUtil.offset(pageNum, pageSize), articles.size());
        int to = Math.min(from + pageSize, articles.size());
        return new ArrayList<>(articles.subList(from, to));
    }

    /** 列表展示字段：摘要（可选读正文）、封面预签名、浏览量兜底 */
    private void fillPublicFields(List<Article> articles, boolean readContent) {
        for (Article article : articles) {
            if (readContent) {
                // 截断标记由提取器给出：按 length() 复判在正文含 emoji（非 BMP）时会漏掉省略号
                TextExtractor.Summary summary = TextExtractor.summarize
                        (rustFsUtil.getContent(ArticleContentKeys.key(article)), 100);
                article.setContent(summary.truncated() ? summary.text() + "..." : summary.text());
            }
            fillCoverUrls(article);
            Long v = article.getViews();
            article.setViews(v != null ? v : 0L);
        }
    }

    /** 关键词归一化：召回与标题 SQL 共用，避免首尾空白影响 LIKE */
    private String normalizeSearchKeyword(String keyword) {
        if (keyword == null) {
            return "";
        }
        String q = keyword.trim().replaceAll("\\s+", " ");
        return q.length() > ContentLimits.SEARCH_KEYWORD_MAX ? q.substring(0, ContentLimits.SEARCH_KEYWORD_MAX) : q;
    }

    /** 站长后台：全站文章分页（联查分类与作者） */
    public PageBean<Article> findAllArticlesInMaster(int pageNum, int pageSize, Integer categoryId,
                                                     Integer state, Integer userId, String search, Integer searchType,
                                                     String nickName, Integer timeOrder) {
        PageBean<Article> pageBean = new PageBean<>();
        int offset = PageUtil.offset(pageNum, pageSize);
        List<Article> allArticles = articleMapper.findAllArticlesInMaster
                (pageNum, pageSize, categoryId, state, userId, offset, search, searchType, nickName, timeOrder);
        fillFullContentAndCover(allArticles);
        pageBean.setItems(allArticles);
        return pageBean;
    }

    @Override
    public boolean canTransfer(int from, int to, int roleType) {
        boolean master = (roleType == CurrentUser.ROLE_MASTER);
        return switch (to) {
            case ArticleState.DRAFT ->
                // 任何已存在的状态都可以回到草稿（下架 / 撤回 / 放弃）
                    from == ArticleState.DRAFT || from == ArticleState.PUBLISHED
                            || from == ArticleState.PENDING || from == ArticleState.REJECTED;
            case ArticleState.PENDING ->
                // 送审：草稿首投、已发布改后重送、已驳回改后重投
                    from == ArticleState.DRAFT || from == ArticleState.PUBLISHED
                            || from == ArticleState.REJECTED || from == ArticleState.PENDING;
            case ArticleState.PUBLISHED ->
                // 仅站长：审核通过（2→1）、直接发布自己的草稿（0→1），
                // 以及「已发布文章改完仍保持已发布」（1→1）。没有最后这条，站长想改个错字
                // 就只能先下架再发布，中间文章是离线的。
                // 注意：文章命中违禁词时，目标状态在 Controller 里已被改成待审，根本走不到这一支。
                    master && (from == ArticleState.PENDING || from == ArticleState.DRAFT
                            || from == ArticleState.PUBLISHED);
            case ArticleState.REJECTED ->
                // 仅站长：驳回待审（2→3），或追回已误审发布的文章（1→3）
                    master && (from == ArticleState.PENDING || from == ArticleState.PUBLISHED);
            default -> false;
        };
    }

    @Override
    public void updateState(int id, int state, String rejectReason, ArticleSnapshot snapshot) {
        if (snapshot == null || snapshot.state() == null || snapshot.version() == null) {
            throw new BusinessException("error", "审核参数缺失，请刷新后重试");
        }
        // 审核入口只做「发布 / 驳回」两类动作；「撤回为草稿」属于作者侧操作，不走这里
        if (state != ArticleState.PUBLISHED && state != ArticleState.REJECTED) {
            log.warn("article assess rejected non-assess target: id={}, target={}", id, state);
            throw new BusinessException("state", "只能通过（1）或驳回（3）！");
        }
        // 驳回必须给理由：作者靠它知道怎么改，空理由等于「不知道为什么被拒」
        String reason = rejectReason == null ? null : rejectReason.trim();
        if (state == ArticleState.REJECTED && (reason == null || reason.isEmpty())) {
            log.warn("article reject without reason: id={}", id);
            throw new BusinessException("error", "驳回理由不能为空！");
        }
        // 审核入口只服务站长，且只允许 2→1 / 2→3 / 1→3（1→3 是追回误审）。
        // 不能复用 canTransfer：它给站长放行 0→1 与 1→1，会让「通过」把作者刚撤回的草稿直接发布，
        // 重复点通过也会再成功一次
        int from = snapshot.state();
        boolean legal = from == ArticleState.PENDING || from == ArticleState.PUBLISHED && state == ArticleState.REJECTED;
        if (!legal) {
            log.warn("illegal article assess transfer rejected: id={}, {} -> {}", id, from, state);
            throw new BusinessException("error", "当前文章状态不允许该操作，请刷新后重试！");
        }
        String lockToken = articleWriteLock.tryAcquire(id);
        if (lockToken == null) {
            throw new ArticleConcurrentEditException("文章正在保存或审核中，请稍后重试");
        }
        try {
            doUpdateState(id, state, reason, snapshot);
        } finally {
            articleWriteLock.release(id, lockToken);
        }
    }

    /** 审核写库；调用方已校验入参并持有文章写锁。 */
    private void doUpdateState(int id, int state, String reason, ArticleSnapshot snapshot) {
        UpdateWrapper<Article> updateWrapper = new UpdateWrapper<>();
        updateWrapper.eq("id", id)
                .eq("version", snapshot.version())
                .setSql("version = version + 1")
                .set("state", state)
                // 驳回记理由；通过发布时清掉上一条，避免「已发布」还挂着旧理由
                .set("reject_reason", state == ArticleState.REJECTED ? truncate(reason) : null);
        if (state == ArticleState.PUBLISHED) {
            // 审核完毕的文章不再挂「命中违禁词」标记：当初已判无伤、或那个词早已从词表移除，
            // 再当敏感稿排在待审列表前面毫无意义。命中的词留在 sensitive_words 里，排查与调词表时还要看。
            updateWrapper.set("sensitive_hit", 0);
            // 通过 = 草稿槽正式发布：指针前移、草稿清空；历史窗口由 cv 推出（最近 10 版）
            updateWrapper.setSql("content_version = content_version + 1");
            updateWrapper.set("content_draft_version", null);
        }
        if (articleMapper.update(null, updateWrapper) != 1) {
            // 0 行只说明「版本对不上」，具体是谁改的要看最新状态：
            // 状态没变 = 内容被保存过（作者改稿）；1→2 = 作者重新提交；→0 = 作者撤回；其余才是别的审核动作
            Article latest = articleMapper.selectById(id);
            if (latest == null) {
                throw new BusinessException("error", "文章已被删除，请刷新列表！");
            }
            if (Objects.equals(latest.getState(), snapshot.state())) {
                throw new BusinessException("error", "文章内容刚被修改（版本已变化），请刷新后重试！");
            }
            if (latest.getState() == ArticleState.PENDING && snapshot.state() == ArticleState.PUBLISHED) {
                throw new BusinessException("error", "作者已重新提交稿件，请刷新列表！");
            }
            if (latest.getState() == ArticleState.DRAFT) {
                throw new BusinessException("error", "作者已把文章撤回为草稿，请刷新列表！");
            }
            throw new BusinessException("error", "这篇文章已被其他站长处理，请刷新列表！");
        }
        // 审核通过 → 待入库；下架/驳回/转草稿 → 待删除
        if (state == ArticleState.PUBLISHED) {
            markIngestPending(id);
        } else {
            markDeletePending(id);
        }
    }

    @Override
    public List<ArticleHistoryEntry> listHistory(int id, int userId) {
        Article article = requireOwnedArticle(id, userId);
        int end = article.getContentVersion() == null ? 0 : article.getContentVersion();
        int start = ArticleContentKeys.historyStart(end);
        List<ArticleHistoryEntry> entries = new ArrayList<>();
        for (int version = start; version <= end; version++) {
            RustFsUtil.ContentObject stored = rustFsUtil.getContentObject(
                    ArticleContentKeys.key(article.getContentBase(), version));
            if (stored == null) {
                log.warn("history version missing: articleId={}, version={}", id, version);
                continue;
            }
            entries.add(toEntry(version, stored, version == end));
        }
        return entries;
    }

    @Override
    public ArticleHistoryEntry readHistory(int id, int version, int userId) {
        Article article = requireOwnedArticle(id, userId);
        int end = article.getContentVersion() == null ? 0 : article.getContentVersion();
        if (version < 1 || version > end) {
            throw new BusinessException("error", "该版本不存在！");
        }
        RustFsUtil.ContentObject stored = rustFsUtil.getContentObject(
                ArticleContentKeys.key(article.getContentBase(), version));
        if (stored == null) {
            throw new BusinessException("error", "该版本正文读取失败，请稍后重试！");
        }
        ArticleHistoryEntry entry = toEntry(version, stored, version == end);
        entry.setContent(RichTextCleaner.cleanToSafeHtml(stored.content()));
        return entry;
    }

    private Article requireOwnedArticle(int id, int userId) {
        Article article = articleMapper.selectById(id);
        if (article == null) {
            throw new BusinessException("error", "文章不存在！");
        }
        if (article.getCreateUser() == null || article.getCreateUser() != userId) {
            throw new ForbiddenException();
        }
        return article;
    }

    private ArticleHistoryEntry toEntry(int version, RustFsUtil.ContentObject stored, boolean current) {
        ArticleHistoryEntry entry = new ArticleHistoryEntry();
        entry.setContentVersion(version);
        entry.setTitle(stored.title());
        entry.setSavedAt(stored.savedAt() == null ? null
                : DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                .withZone(ZoneId.systemDefault()).format(stored.savedAt()));
        entry.setCurrent(current);
        return entry;
    }

    /** 按字符数截断（列宽 200），避免超长理由在写库时抛 Data too long */
    private String truncate(String text) {
        if (text == null || text.length() <= ReasonLimits.MAX_REASON_LENGTH) {
            return text;
        }
        return text.substring(0, ReasonLimits.MAX_REASON_LENGTH);
    }

    /** 入库/删除标记的换边合成一条：分两条命令时退出会让同一 id 同时挂在两个集合，或两边都不在。 */
    private static final DefaultRedisScript<Long> MARK_SWAP_SCRIPT = new DefaultRedisScript<>(
            "redis.call('SADD', KEYS[1], ARGV[1]) "
                    + "redis.call('SREM', KEYS[2], ARGV[1]) "
                    + "return 1",
            Long.class);

    /**
     * 标记文章待入库/更新到 agent 知识库（幂等，写入 Redis Set，由定时任务批量处理）。
     *
     * <p>刻意**不看 {@code rpc.agent.enabled}**：意向先落队列，agent 关着也照记。否则「agent 关闭期间
     * 删掉的文章」永远不进删除队列，之后开启 agent 也清不掉索引里的幽灵条目（全量对账是另一道兜底）。</p>
     */
    private void markIngestPending(Integer articleId) {
        if (articleId == null) {
            return;
        }
        String id = String.valueOf(articleId);
        try {
            // 后到操作覆盖先到操作：加一边、去另一边在同一个 Lua 里完成
            stringRedisTemplateArticle.execute(MARK_SWAP_SCRIPT,
                    List.of(AGENT_INGEST_KEY, AGENT_DELETE_KEY), id);
        } catch (Exception e) {
            log.warn("mark ingest pending failed: articleId={}", articleId, e);
        }
    }

    /**
     * 标记文章待从 agent 知识库删除（幂等，写入 Redis Set，由定时任务批量处理）。
     *
     * <p>同 {@code markIngestPending}：不看 agent 开关——删除意向丢一次，索引里就永久留一条幽灵。</p>
     */
    private void markDeletePending(Integer articleId) {
        if (articleId == null) {
            return;
        }
        String id = String.valueOf(articleId);
        try {
            // 后到操作覆盖先到操作：加一边、去另一边在同一个 Lua 里完成
            stringRedisTemplateArticle.execute(MARK_SWAP_SCRIPT,
                    List.of(AGENT_DELETE_KEY, AGENT_INGEST_KEY), id);
        } catch (Exception e) {
            log.warn("mark delete pending failed: articleId={}", articleId, e);
        }
    }

    @Override
    public void addViews(String username, int articleId) {
        Article article = articleMapper.selectById(articleId);
        if (article == null || article.getState() == null || article.getState() != ArticleState.PUBLISHED) {
            return;
        }
        String dedupKey = RedisKeys.viewDedupKey(ARTICLE_PENDING_VIEWS_KEY, username, articleId);
        // 原子去重：抢占成功才算一次新浏览，避免并发下同一人把计数刷高
        Boolean firstView = stringRedisTemplateArticle.opsForValue()
                .setIfAbsent(dedupKey, "", 1, TimeUnit.DAYS);
        if (!Boolean.TRUE.equals(firstView)) {
            return;
        }

        stringRedisTemplateArticle.opsForHash().increment(ARTICLE_PENDING_VIEWS_KEY,
                String.valueOf(articleId), 1);
    }

    @Override
    public List<Article> getViewsTop10() {
        String cacheKey = RedisKeys.ARTICLE_HOT_TOP10;
        List<Article> cached = readHotArticlesCache(cacheKey);
        if (cached != null) {
            return cached;
        }
        List<Article> articles = articleMapper.getHotArticlesTop10();
        writeHotArticlesCache(cacheKey, articles);
        return articles;
    }

    /** 读热门文章缓存：用 JSON 而非逗号拼接（标题可含逗号）；缓存损坏时返回 {@code null} 并清键，由调用方回源。 */
    private List<Article> readHotArticlesCache(String cacheKey) {
        String cached = stringRedisTemplateArticle.opsForValue().get(cacheKey);
        if (cached == null) {
            return null;
        }
        try {
            return OBJECT_MAPPER.readValue(cached, new TypeReference<>() {
            });
        } catch (Exception e) {
            log.warn("hot articles cache unreadable, fallback to db: key={}", cacheKey, e);
            stringRedisTemplateArticle.delete(cacheKey);
            return null;
        }
    }

    /** 写热门文章缓存。写失败只记日志——缓存是加速手段，不该影响主流程。 */
    private void writeHotArticlesCache(String cacheKey, List<Article> articles) {
        try {
            stringRedisTemplateArticle.opsForValue().set(cacheKey,
                    OBJECT_MAPPER.writeValueAsString(articles),
                    HOT_ARTICLES_TTL_MINUTES, TimeUnit.MINUTES);
        } catch (Exception e) {
            log.warn("write hot articles cache failed: key={}", cacheKey, e);
        }
    }

    // ---- 文章评论 ----

    @Override
    public boolean addComment(Comment comment) {
        comment.setCreateTime(LocalDateTime.now());
        return commentMapper.insert(comment) == 1;
    }

    @Override
    public boolean deleteComment(int id) {
        return commentMapper.deleteById(id) == 1;
    }

    @Override
    public int findAllCommentsCount(Integer articleId) {
        return commentMapper.findAllCommentsCount(articleId);
    }

    @Override
    public List<Comment> findAllComments(int pageNum, int pageSize, Integer articleId) {
        int offset = PageUtil.offset(pageNum, pageSize);
        List<Comment> comments = commentMapper.findAllComments(offset, pageSize, articleId);
        for (Comment comment : comments) {
            if (!StringUtils.isBlank(comment.getUserPic())) {
                comment.setUserPicSrc(rustFsUtil.getPciUrl(comment.getUserPic()));
                comment.setUserPicThumbSrc(rustFsUtil.getThumbUrl(comment.getUserPic()));
            } else {
                comment.setUserPicSrc("");
                comment.setUserPicThumbSrc("");
            }
        }
        return comments;
    }

    @Override
    public Comment findCommentById(int commentId) {
        return commentMapper.selectById(commentId);
    }
}
