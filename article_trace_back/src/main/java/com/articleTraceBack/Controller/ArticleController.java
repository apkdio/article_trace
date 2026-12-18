package com.articleTraceBack.Controller;

import com.articleTraceBack.Service.ArticleService;
import com.articleTraceBack.Service.CategoryService;
import com.articleTraceBack.Service.UserService;
import com.articleTraceBack.Service.Support.ArticlePublishPolicy;
import com.articleTraceBack.Service.Support.ArticleReviewLock;
import com.articleTraceBack.Service.Support.ArticleSensitivityGuard;
import com.articleTraceBack.Utils.AhoCorasickUtil;
import com.articleTraceBack.Utils.ArticleContentKeys;
import com.articleTraceBack.exception.BusinessException;
import com.articleTraceBack.exception.ForbiddenException;
import com.articleTraceBack.Utils.PageUtil;
import com.articleTraceBack.Utils.RichTextCleaner;
import com.articleTraceBack.Utils.CurrentUser;
import com.articleTraceBack.Utils.IPUtil;
import com.articleTraceBack.config.SiteFeatureProperties;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.ArticleHistoryEntry;
import com.articleTraceBack.pojo.ArticleSnapshot;
import com.articleTraceBack.pojo.Comment;
import com.articleTraceBack.pojo.PageBean;
import com.articleTraceBack.pojo.Result;
import com.articleTraceBack.pojo.User;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import com.articleTraceBack.annotation.AllowAnonymous;
import com.articleTraceBack.annotation.RequireRole;
import com.articleTraceBack.constant.ArticleState;
import com.articleTraceBack.constant.ContentLimits;

@RestController
@RequestMapping("/article")

public class ArticleController {
    private final CategoryService categoryService;
    private final ArticleService articleService;
    private final ArticleReviewLock articleReviewLock;
    private final UserService userService;
    private final SiteFeatureProperties siteFeatures;
    @Value("${Password.masterPass}")
    private String masterPassword;


    public ArticleController(CategoryService categoryService, ArticleService articleService,
                             ArticleReviewLock articleReviewLock, UserService userService,
                             SiteFeatureProperties siteFeatures) {
        this.categoryService = categoryService;
        this.articleService = articleService;
        this.articleReviewLock = articleReviewLock;
        this.userService = userService;
        this.siteFeatures = siteFeatures;
    }

    /** 我的文章分页（可按分类 / 状态 / 关键词筛选） */
    @RequireRole({CurrentUser.ROLE_MASTER, CurrentUser.ROLE_AUTHOR})
    @GetMapping("/list")
    public Result<PageBean<Article>> articlesList(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "5") int pageSize,
            @RequestParam(required = false) Integer categoryId,
            @RequestParam(required = false) Integer state,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Integer timeOrder) {
        pageNum = PageUtil.normalizePageNum(pageNum);
        pageSize = PageUtil.normalizePageSize(pageSize);
        timeOrder = normalizeTimeOrder(timeOrder);
        int uid = CurrentUser.require().id();
        int totalArticles = articleService.findAllArticlesWithConditions(uid, categoryId, state, search);
        int pageTotal = PageUtil.pageTotal(totalArticles, pageSize);
        if (pageTotal == 0) {
            // 没有数据不是错误：空页让前端渲染空状态，而不是弹「无数据」的红框
            return Result.success(new PageBean<>(0, List.of()));
        }
        if (pageNum > pageTotal) {
            pageNum = pageTotal;
        }
        PageBean<Article> allArticles = articleService.findAllArticlesWithPage(uid, pageNum,
                pageSize, categoryId, state, search, timeOrder);
        allArticles.setTotal(totalArticles);
        return Result.success(allArticles);
    }

    /** 新增文章；封面随本次请求以 multipart 一起提交，避免出现封面已上传、文章未保存的孤儿对象。 */
    @RequireRole({CurrentUser.ROLE_MASTER, CurrentUser.ROLE_AUTHOR})
    @PostMapping("/add")
    public Result<Map<String, Object>> addArticle(@RequestPart("article") @Validated Article article,
                                                  @RequestPart(value = "cover", required = false) MultipartFile cover) {
        // 先认登录态：未登录时不该先跑封面上限这类业务校验，否则 401 会伪装成 200 + 字段错误
        CurrentUser.Session me = CurrentUser.require();
        ensureCoverSize(cover);
        int uid = me.id();
        String username = me.username();
        String articleTitle = article.getTitle();
        String content = article.getTitle() + article.getContent();
        String cleanContent = RichTextCleaner.cleanToPlainText(content);
        // 不拆箱：此前写成 int 接收，请求不带 categoryId 会直接 NPE 500
        Integer categoryId = article.getCategoryId();
        if (categoryId == null) {
            throw new BusinessException("categoryId", "文章类型不能为空！");
        }
        if (articleService.findArticleByUserAndTitle(uid, articleTitle) != null) {
            throw new BusinessException("title", "你已写过同名文章！");
        }
        if (categoryService.findById(categoryId) == null) {
            throw new BusinessException("categoryId", "文章类型不存在！");
        }
        article.setCreateUser(uid);
        // 新增不接受客户端 id（防止借 insertOrUpdate 覆盖他人文章）
        article.setId(null);
        // 目标状态由服务端按「草稿 / 提交」意图 + 角色决定，不信任请求体
        // 作者只能传待审状态，不可直接发布
        Integer target = ArticlePublishPolicy.resolveTargetState(article.getState(), me.type());
        if (target == null) {
            throw new BusinessException("state", "非合理值！");
        }
        // 草稿不扫（见 shouldCheckSensitive）；送审 / 发布命中则一律转待审，站长也不例外——
        // 站长是唯一能改词库的人，只有让命中结果落进他能看见的审核队列，误伤才能反馈回词表。
        // 先看这篇文章是不是草稿，草稿不做审核
        List<AhoCorasickUtil.Match> matches = ArticleSensitivityGuard.shouldCheckSensitive(target)
                ? articleService.containsSensitive(cleanContent)
                : List.of();
        // 所有角色均需要通过违规检测
        target = ArticleSensitivityGuard.applySensitiveVerdict(target, !matches.isEmpty());
        article.setState(target);
        ArticleSensitivityGuard.applyMark(article, matches);
        // 新增没有旧版本可比，快照传 null；版本从 0 开始
        articleService.articleAddOrUpdate(article, 0, cover, username, null);
        return Result.success(savedResult(article, me.type()));
    }

    /** 更新文章。封面随本次请求一起提交；不传 cover 时按 {@code article.coverImg} 决定保留还是清空。 */
    @RequireRole({CurrentUser.ROLE_MASTER, CurrentUser.ROLE_AUTHOR})
    @PatchMapping("/update/{id}")
    public Result<Map<String, Object>> update(@PathVariable("id") int id,
                                              @RequestPart("article") @Validated Article article,
                                              @RequestPart(value = "cover", required = false) MultipartFile cover) {
        // 同上：先认登录态，未登录时不暴露「文章是否存在」
        CurrentUser.Session me = CurrentUser.require();
        ensureCoverSize(cover);
        Article art = articleService.findArticleMetaById(id);
        if (art == null) {
            throw new BusinessException("error", "文章不存在！");
        }
        int uid = me.id();
        int roleType = me.type();
        String username = me.username();
        String articleTitle = article.getTitle();
        String content = article.getTitle() + article.getContent();
        String cleanContent = RichTextCleaner.cleanToPlainText(content);
        // 同上：不能直接拆箱，缺失时要给明确提示而不是 500
        Integer categoryId = article.getCategoryId();
        if (categoryId == null) {
            throw new BusinessException("categoryId", "文章类型不能为空！");
        }
        article.setCreateUser(uid);
        article.setId(id);
        if (art.getCreateUser() != uid) {
            throw new BusinessException("error", "非法用户更新请求！");
        }
        Article byName = articleService.findArticleByUserAndTitle(uid, articleTitle);
        // 现在限定查找的范围为同作者的所有文章，意味着查重仅在同作者的全部文章范围内
        if (byName != null && (!Objects.equals(byName.getId(), article.getId()))) {
            throw new BusinessException("title", "你已经写过同名文章了！");
        }
        if (categoryService.findById(categoryId) == null) {
            throw new BusinessException("categoryId", "文章类型不存在！");
        }
        // 内容、归属、重名都校验通过后，最后判定状态流转是否合法
        // （放在末尾是为了不遮蔽原有的内容类报错）
        Integer target = ArticlePublishPolicy.resolveTargetState(article.getState(), roleType);
        if (target == null) {
            throw new BusinessException("state", "非合理值！");
        }
        // 草稿不扫（见 shouldCheckSensitive）；命中则流转目标固定为待审（站长也一样），再交给状态机判断
        List<AhoCorasickUtil.Match> matches = ArticleSensitivityGuard.shouldCheckSensitive(target)
                ? articleService.containsSensitive(cleanContent)
                : List.of();
        target = ArticleSensitivityGuard.applySensitiveVerdict(target, !matches.isEmpty());
        // 目标与当前一致时（例如已在待审的稿子再保存）不是流转，跳过状态机：否则会误报「不允许」
        if (!target.equals(art.getState())
                && !articleService.canTransfer(art.getState(), target, roleType)) {
            throw new BusinessException("state", "当前文章状态不允许该操作！");
        }
        article.setState(target);
        ArticleSensitivityGuard.applyMark(article, matches);
        // 快照取「进入接口时」的读数：保存与审核并发时，版本号 CAS 会让后到的一方落空。
        // 前端传了加载时的版本就以客户端为准，没传则回退到本次入口读数（兼容旧前端）
        Long expectedVersion = article.getVersion() != null ? article.getVersion() : art.getVersion();
        ArticleSnapshot snapshot = new ArticleSnapshot(art.getState(), ArticleContentKeys.key(art),
                art.getCoverImg(), expectedVersion);
        articleService.articleAddOrUpdate(article, 1, cover, username, snapshot);
        return Result.success(savedResult(article, roleType));
    }

    /** 封面上限：multipart 的 max-file-size 要装得下正文 JSON（5MB 图片），封面改在应用层单独限 3MB */
    private void ensureCoverSize(MultipartFile cover) {
        if (cover != null && cover.getSize() > ContentLimits.COVER_MAX_BYTES) {
            throw new BusinessException("cover",
                    "封面图片不能超过 " + (ContentLimits.COVER_MAX_BYTES / 1024 / 1024) + "MB！");
        }
    }

    /** 发布时间排序：1 升序 / -1 降序，其余值按默认顺序 */
    private Integer normalizeTimeOrder(Integer timeOrder) {
        return (timeOrder != null && (timeOrder == 1 || timeOrder == -1)) ? timeOrder : null;
    }

    /** 保存成功后的回执：告知前端落到了哪个状态；命中词只回给站长，避免作者拿词表逐条试探。 */
    private Map<String, Object> savedResult(Article article, int roleType) {
        boolean hit = article.getSensitiveHit() != null && article.getSensitiveHit() == 1;
        Map<String, Object> data = new HashMap<>();
        data.put("state", article.getState());
        data.put("sensitiveHit", hit);
        if (hit && roleType == CurrentUser.ROLE_MASTER) {
            data.put("sensitiveWords", article.getSensitiveWords());
        }
        return data;
    }

    /** 删除文章：作者本人直删，他人需站长身份 + 站长密码 */
    @RequireRole({CurrentUser.ROLE_MASTER, CurrentUser.ROLE_AUTHOR})
    @DeleteMapping("/delete")
    public Result<String> deleteArticle(@RequestParam int articleId, String masterPass) {
        CurrentUser.Session me = CurrentUser.require();
        int uid = me.id();
        Article art = articleService.findArticleMetaById(articleId);
        if (art == null) {
            throw new BusinessException("error", "未找到文章!");
        }
        if (art.getCreateUser() != uid) {
            if (!me.isMaster()) {
                throw new BusinessException("error", "非法用户删除请求！");
            }
            if (!Objects.equals(masterPass, masterPassword)) {
                throw new BusinessException("error", "站长密码错误！");
            }
        }
        articleService.deleteArticle(articleId);
        return Result.success();
    }


    /** 我的文章统计（总数 / 待审 / 已发布 / 已驳回） */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @GetMapping("/count")
    public Result<Map<String, Object>> count() {
        int userId = CurrentUser.require().id();
        int totalArticles = articleService.findAllArticlesCountInMaster(null, null, userId, null, null, null);
        int waitAccessTotal = articleService.findAllArticlesCountInMaster(null, ArticleState.PENDING, userId, null, null, null);
        int accessTotal = articleService.findAllArticlesCountInMaster(null, ArticleState.PUBLISHED, userId, null, null, null);
        int rejectTotal = articleService.findAllArticlesCountInMaster(null, ArticleState.REJECTED, userId, null, null, null);
        Map<String, Object> count = new HashMap<>();
        count.put("totalArticles", totalArticles);
        count.put("waitAccessTotal", waitAccessTotal);
        count.put("accessTotal", accessTotal);
        count.put("rejectTotal", rejectTotal);
        return Result.success(count);
    }

    /** 版本探针：作者本人或站长可查，只回 version / state / updateTime，供编辑抽屉轮询冲突 */
    @RequireRole({CurrentUser.ROLE_MASTER, CurrentUser.ROLE_AUTHOR})
    @GetMapping("/version/{id}")
    public Result<Map<String, Object>> articleVersion(@PathVariable int id) {
        CurrentUser.Session me = CurrentUser.require();
        Article meta = articleService.findArticleMetaById(id);
        if (meta == null) {
            throw new BusinessException("error", "文章不存在！");
        }
        if (!me.isMaster() && !Objects.equals(meta.getCreateUser(), me.id())) {
            throw new ForbiddenException();
        }
        return Result.success(versionOf(meta));
    }

    /** 版本探针（批量，站长）：审核列表轮询用，一次最多 50 篇 */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @PostMapping("/versions")
    public Result<List<Map<String, Object>>> articleVersions(@RequestBody List<Integer> ids) {
        if (!CurrentUser.require().isMaster()) {
            throw new ForbiddenException();
        }
        if (ids == null || ids.isEmpty()) {
            return Result.success(List.of());
        }
        if (ids.size() > ContentLimits.VERSION_BATCH_MAX) {
            throw new BusinessException("error", "一次最多查询 " + ContentLimits.VERSION_BATCH_MAX + " 篇文章的版本！");
        }
        return Result.success(articleService.findArticleMetasByIds(ids).stream()
                .map(this::versionOf).toList());
    }

    private Map<String, Object> versionOf(Article article) {
        Map<String, Object> data = new HashMap<>();
        data.put("id", article.getId());
        data.put("version", article.getVersion());
        data.put("state", article.getState());
        data.put("updateTime", article.getUpdateTime());
        return data;
    }

    /** 进入审核：占住这篇文章，避免两个站长同时审；TTL 10 分钟，审核完成或离开时释放 */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @PostMapping("/review-lock/{id}")
    public Result<String> acquireReviewLock(@PathVariable int id) {
        CurrentUser.Session me = CurrentUser.require();
        if (!me.isMaster()) {
            throw new ForbiddenException();
        }
        if (articleService.findArticleMetaById(id) == null) {
            throw new BusinessException("error", "文章不存在！");
        }
        if (!articleReviewLock.tryLock(id, me.id(), me.username())) {
            throw new BusinessException("error", "当前文章审核工作已有其他审核介入");
        }
        return Result.success();
    }

    /** 离开审核：释放占用 */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @DeleteMapping("/review-lock/{id}")
    public Result<String> releaseReviewLock(@PathVariable int id) {
        CurrentUser.Session me = CurrentUser.require();
        if (!me.isMaster()) {
            throw new ForbiddenException();
        }
        articleReviewLock.release(id, me.id());
        return Result.success();
    }

    /** 全站文章分页（站长，支持按标题或作者检索） */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @GetMapping("/manageArticles")
    public Result<PageBean<Article>> manageArticles(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "5") int pageSize,
            @RequestParam(required = false) Integer categoryId,
            @RequestParam(required = false) Integer state,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Integer searchType,
            @RequestParam(required = false) Integer timeOrder) {
        pageNum = PageUtil.normalizePageNum(pageNum);
        pageSize = PageUtil.normalizePageSize(pageSize);
        timeOrder = normalizeTimeOrder(timeOrder);
        // 没有关键词就别带搜索类型：否则 SQL 会拼出 title like '%NULL%'，把整页过滤成空
        if (search == null || search.isBlank()) {
            searchType = null;
        }
        CurrentUser.Session me = CurrentUser.requireMaster();
        Integer userId = me.id();
        int totalArticles = articleService.findAllArticlesCountInMaster(categoryId, state, userId, search, searchType, null);
        // 没有数据**不是错误**：返回空页让前端照常渲染空表即可。
        // 以前这里返回 code=1「无数据！」，审核中心就会为一个空列表弹红色错误框。
        int pageTotal = PageUtil.pageTotal(totalArticles, pageSize);
        if (pageTotal > 0 && pageNum > pageTotal) {
            pageNum = pageTotal;
        }
        PageBean<Article> allArticles = articleService.findAllArticlesInMaster(pageNum,
                pageSize, categoryId, state, userId, search, searchType, null, timeOrder);
        allArticles.setTotal(totalArticles);
        return Result.success(allArticles);
    }

    /** 审核文章：通过（1）或驳回（3）（站长）；驳回必须给理由，作者会看到 */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @PatchMapping("/assess")
    public Result<String> assessArticle(@RequestParam int id, @RequestParam int state,
                                        @RequestParam(required = false) String rejectReason,
                                        @RequestParam(required = false) Long version) {
        CurrentUser.Session me = CurrentUser.requireMaster();
        // 审核只做「通过 / 驳回」；不先拦住非法目标状态，会被 updateState 挡下后误报成「刚被修改」
        if (state != ArticleState.PUBLISHED && state != ArticleState.REJECTED) {
            throw new BusinessException("state", "只能通过（1）或驳回（3）！");
        }
        if (state == ArticleState.REJECTED
                && (rejectReason == null || rejectReason.isBlank())) {
            throw new BusinessException("error", "驳回理由不能为空！");
        }
        Article meta = articleService.findArticleMetaById(id);
        if (meta == null) {
            throw new BusinessException("error", "文章不存在！");
        }
        Long expectedVersion = version != null ? version : meta.getVersion();
        ArticleSnapshot snapshot = new ArticleSnapshot(meta.getState(), ArticleContentKeys.key(meta),
                meta.getCoverImg(), expectedVersion);
        articleService.updateState(id, state, rejectReason, snapshot);
        // 审核完成即释放占用，不必等 TTL
        articleReviewLock.release(id, me.id());
        return Result.success();
    }

    /** 时光机：本人文章的已发布版本列表 */
    @RequireRole({CurrentUser.ROLE_MASTER, CurrentUser.ROLE_AUTHOR})
    @GetMapping("/history/{id}")
    public Result<List<ArticleHistoryEntry>> history(@PathVariable("id") int id) {
        CurrentUser.Session me = CurrentUser.require();
        return Result.success(articleService.listHistory(id, me.id()));
    }

    /** 时光机：取某一版正文（只读） */
    @RequireRole({CurrentUser.ROLE_MASTER, CurrentUser.ROLE_AUTHOR})
    @GetMapping("/history/{id}/{version}")
    public Result<ArticleHistoryEntry> historyVersion(@PathVariable("id") int id,
                                                      @PathVariable("version") int version) {
        CurrentUser.Session me = CurrentUser.require();
        return Result.success(articleService.readHistory(id, version, me.id()));
    }

    /** 公开文章分页（分类 / 关键词 / 作者筛选，仅已发布）；带关键词时由 service 决定混合召回还是标题匹配 */
    @AllowAnonymous
    @GetMapping("/public/list")
    public Result<PageBean<Article>> getArticles(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) Integer categoryId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Integer searchType,
            @RequestParam(required = false) String nickName) {
        pageNum = PageUtil.normalizePageNum(pageNum);
        pageSize = PageUtil.normalizePageSize(pageSize);
        if (searchType != null && search == null) {
            searchType = null;
        }
        return Result.success(articleService.findAllArticlesInPublic(pageNum,
                pageSize, categoryId, ArticleState.PUBLISHED, search, searchType, nickName));
    }

    /** 公开文章详情（未发布不可见） */
    @AllowAnonymous
    @GetMapping("/public/{id}")
    public Result<Article> getArticleById(@PathVariable int id) {
        Article article = articleService.findArticleByIdWithEntity(id);
        if (article == null) {
            throw new BusinessException("文章不存在!");
        }
        if (article.getState() != ArticleState.PUBLISHED) {
            throw new BusinessException("文章未发布！");
        }
        article.setViews(article.getViews() != null ? article.getViews() : 0L);
        CurrentUser.Session me = CurrentUser.optional();
        articleService.fillDetailStats(article, me == null ? null : me.id());
        article.setWriterInfo(userService.findWriterInfoByUsername(article.getAuthorUsername()));
        article.hideAuthorFields();
        return Result.success(article);
    }

    /** 热门文章 Top10 */
    @AllowAnonymous
    @GetMapping("/public/hot")
    public Result<List<Article>> hotArticles() {
        List<Article> articles = articleService.getViewsTop10();
        return Result.success(articles);
    }

    /** 上报浏览量（登录按用户名去重，匿名按 IP+UA） */
    @AllowAnonymous
    @PatchMapping("/public/{articleId}/views")
    public void addViews(@PathVariable int articleId, HttpServletRequest request) {
        CurrentUser.Session me = CurrentUser.optional();
        String username;
        if (me != null) {
            username = me.username();
        } else {
            username = IPUtil.mixOf(request);
        }
        articleService.addViews(username, articleId);
    }

    /** 文章评论分页（公开） */
    @AllowAnonymous
    @GetMapping("/{articleId}/comments")
    public Result<PageBean<Comment>> getComments(
            @PathVariable int articleId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize) {
        pageNum = PageUtil.normalizePageNum(pageNum);
        pageSize = PageUtil.normalizePageSize(pageSize);
        int totalComments = articleService.findAllCommentsCount(articleId);
        PageBean<Comment> allComments = new PageBean<>();
        if (totalComments == 0) {
            // 空评论不是错误：返回空页，前端显示「暂无评论」占位
            return Result.success(new PageBean<>(0, List.of()));
        }
        int pageTotal = PageUtil.pageTotal(totalComments, pageSize);
        if (pageNum > pageTotal) pageNum = pageTotal;
        List<Comment> comments = articleService.findAllComments(pageNum, pageSize, articleId);
        allComments.setTotal(totalComments);
        allComments.setItems(comments);
        return Result.success(allComments);
    }

    /** 发表评论（需登录，含敏感词与长度校验）；articleId 以路径为准 */
    @PostMapping("/{articleId}/comments")
    public Result<String> addComment(@PathVariable int articleId,
                                     @RequestBody @Validated Comment comment) {
        int id = CurrentUser.require().id();
        // 单用户态下关闭「新增」评论；列表接口 getComments 不动，历史评论照常展示
        if (!siteFeatures.isCommentEnabled()) {
            throw new BusinessException("评论功能暂未开放！");
        }
        comment.setArticleId(articleId);
        User addComment = userService.findUserById(id);
        if (addComment == null || addComment.getNickname() == null || addComment.getEmail() == null) {
            throw new BusinessException("请完善用户信息！");
        }
        String commentWord = comment.getContent();
        List<AhoCorasickUtil.Match> matches = articleService.containsSensitive(commentWord);
        if (!matches.isEmpty()) {
            throw new BusinessException("评论内容含有敏感词！");
        }
        if (comment.getContent().length() > ContentLimits.COMMENT_MAX) {
            throw new BusinessException("评论内容过长！");
        }
        if (!Objects.equals(comment.getUserId(), id)) {
            throw new BusinessException("非本人添加！");
        }
        if (!articleService.addComment(comment)) {
            throw new BusinessException("添加失败！");
        }
        return Result.success();
    }

    /** 删除评论（站长 / 文章作者 / 评论本人） */
    @DeleteMapping("/comments/{commentId}")
    public Result<String> deleteComment(@PathVariable int commentId,
                                        @RequestParam int articleId) {
        CurrentUser.Session me = CurrentUser.require();
        int userId = me.id();
        if (me.isMaster()) {
            if (!articleService.deleteComment(commentId)) {
                throw new BusinessException("删除失败！");
            }
            return Result.success();
        } else if (me.isAuthor()) {
            // 文章可能已被并发删除，取不到就当「作者这一路」不成立，继续往下走评论人判定
            Article article = articleService.findArticleMetaById(articleId);
            if (article != null && userId == article.getCreateUser()) {
                if (!articleService.deleteComment(commentId)) {
                    throw new BusinessException("删除失败！");
                }
                return Result.success();
            }
        }
        // 评论已被删除（重复点删除）时没有归属可判，直接当作删除失败
        Comment comment = articleService.findCommentById(commentId);
        if (comment == null) {
            throw new BusinessException("评论不存在或已被删除！");
        }
        if (userId == comment.getUserId()) {
            if (!articleService.deleteComment(commentId)) {
                throw new BusinessException("删除失败！");
            }
            return Result.success();
        }
        throw new BusinessException("非本人删除！");
    }

    /** 点赞（幂等，需登录） */
    @PutMapping("/{articleId}/like")
    public Result<Map<String, Object>> like(@PathVariable int articleId) {
        int userId = CurrentUser.require().id();
        return Result.success(articleService.like(articleId, userId));
    }

    /** 取消点赞（幂等，需登录） */
    @DeleteMapping("/{articleId}/like")
    public Result<Map<String, Object>> unlike(@PathVariable int articleId) {
        int userId = CurrentUser.require().id();
        return Result.success(articleService.unlike(articleId, userId));
    }

    /** 收藏（幂等，需登录） */
    @PutMapping("/{articleId}/favorite")
    public Result<Map<String, Object>> favorite(@PathVariable int articleId) {
        int userId = CurrentUser.require().id();
        return Result.success(articleService.favorite(articleId, userId));
    }

    /** 取消收藏（幂等，需登录） */
    @DeleteMapping("/{articleId}/favorite")
    public Result<Map<String, Object>> unfavorite(@PathVariable int articleId) {
        int userId = CurrentUser.require().id();
        return Result.success(articleService.unfavorite(articleId, userId));
    }
}
