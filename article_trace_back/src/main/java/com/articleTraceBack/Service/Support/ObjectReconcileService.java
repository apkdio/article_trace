package com.articleTraceBack.Service.Support;

import com.articleTraceBack.Utils.ArticleContentKeys;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.mapper.AvatarApplyMapper;
import com.articleTraceBack.mapper.CommentMapper;
import com.articleTraceBack.mapper.UserMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.AvatarApply;
import com.articleTraceBack.pojo.Comment;
import com.articleTraceBack.pojo.User;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import com.articleTraceBack.constant.ApplyStatus;

/**
 * RustFS 对象对账：MySQL 出白名单，桶里列对象，删没人引用且足够旧的孤儿。
 *
 * <p>只做正向清理：白名单有、对象没有只统计不修。删除受 {@code dryRun}、单轮上限与孤儿比例阈值约束，
 * 任何一步白名单查询失败都直接抛出、不进入删除。</p>
 */
@Slf4j
@Service
public class ObjectReconcileService {

    /** 正文对象形态：xxx_v3.json（版本化之后） */
    private static final Pattern CONTENT_VERSIONED = Pattern.compile("_v\\d+\\.json$");
    /** 迁移前的正文对象形态：时间戳-用户id[-随机8位].json，迁移时复制成了 _v1 原件留着，属于要清的孤儿 */
    private static final Pattern CONTENT_LEGACY = Pattern.compile("^\\d+-\\d+(?:-[0-9a-f]{8})?\\.json$");
    /** 图片对象形态：可带 thumb_ 前缀、常见图片扩展名（历史 key 没有统一格式，只拦明显非图片的东西） */
    private static final Pattern IMAGE_KEY = Pattern.compile(
            "^(thumb_)?[A-Za-z0-9._-]+\\.(jpg|jpeg|png|gif|webp|bmp)$", Pattern.CASE_INSENSITIVE);

    private final ArticleMapper articleMapper;
    private final UserMapper userMapper;
    private final CommentMapper commentMapper;
    private final AvatarApplyMapper avatarApplyMapper;
    private final RustFsUtil rustFsUtil;

    @Value("${rustfs.reconcile.dryRun:true}")
    private boolean dryRun;
    @Value("${rustfs.reconcile.graceHours:24}")
    private int graceHours;
    @Value("${rustfs.reconcile.deleteLimit:500}")
    private int deleteLimit;
    @Value("${rustfs.reconcile.abortRatio:0.3}")
    private double abortRatio;

    public ObjectReconcileService(ArticleMapper articleMapper, UserMapper userMapper,
                                  CommentMapper commentMapper, AvatarApplyMapper avatarApplyMapper,
                                  RustFsUtil rustFsUtil) {
        this.articleMapper = articleMapper;
        this.userMapper = userMapper;
        this.commentMapper = commentMapper;
        this.avatarApplyMapper = avatarApplyMapper;
        this.rustFsUtil = rustFsUtil;
    }

    /** 对三个业务桶各跑一轮对账 */
    public void reconcileAll() {
        Map<String, Set<String>> whitelist = buildWhitelist();
        reconcileBucket("json", whitelist.getOrDefault("json", Set.of()));
        reconcileBucket("image", whitelist.getOrDefault("image", Set.of()));
        reconcileBucket("avatar", whitelist.getOrDefault("avatar", Set.of()));
    }

    /**
     * 白名单：content 桶按版本窗口与草稿槽展开；图片桶收封面、当前头像、评论头像；
     * avatar 桶只保护待审对象（审核通过/拒绝时链路已经删过）。
     */
    private Map<String, Set<String>> buildWhitelist() {
        Map<String, Set<String>> whitelist = new HashMap<>();
        whitelist.put("json", new HashSet<>());
        whitelist.put("image", new HashSet<>());
        whitelist.put("avatar", new HashSet<>());

        List<Article> articles = articleMapper.selectList(new QueryWrapper<Article>()
                .select("content_base", "content_version", "content_draft_version", "cover_img"));
        for (Article article : articles) {
            String base = article.getContentBase();
            if (base != null && !base.isEmpty()) {
                int published = article.getContentVersion() == null ? 0 : article.getContentVersion();
                for (int version = ArticleContentKeys.historyStart(published); version <= published; version++) {
                    whitelist.get("json").add(ArticleContentKeys.key(base, version));
                }
                if (article.getContentDraftVersion() != null) {
                    whitelist.get("json").add(ArticleContentKeys.key(base, article.getContentDraftVersion()));
                }
            }
            addImage(whitelist.get("image"), article.getCoverImg());
        }

        for (User user : userMapper.selectList(new QueryWrapper<User>().select("user_pic"))) {
            addImage(whitelist.get("image"), user.getUserPic());
        }
        for (Comment comment : commentMapper.selectList(new QueryWrapper<Comment>().select("user_pic"))) {
            addImage(whitelist.get("image"), comment.getUserPic());
        }
        for (AvatarApply apply : avatarApplyMapper.selectList(new QueryWrapper<AvatarApply>()
                .select("pending_pic").eq("status", ApplyStatus.PENDING))) {
            addImage(whitelist.get("avatar"), apply.getPendingPic());
        }
        return whitelist;
    }

    private static void addImage(Set<String> target, String key) {
        if (key == null || key.isBlank()) {
            return;
        }
        target.add(key);
        target.add(RustFsUtil.THUMB_PREFIX + key);
    }

    private void reconcileBucket(String type, Set<String> whitelist) {
        List<RustFsUtil.StoredObject> objects = new ArrayList<>();
        rustFsUtil.listObjects(type, objects::add);

        Pattern form = "json".equals(type) ? CONTENT_VERSIONED : IMAGE_KEY;
        Instant cutoff = Instant.now().minus(graceHours, ChronoUnit.HOURS);
        List<RustFsUtil.StoredObject> orphans = new ArrayList<>();
        int referenced = 0;
        int tooYoung = 0;
        int unknown = 0;
        for (RustFsUtil.StoredObject object : objects) {
            if (whitelist.contains(object.key())) {
                referenced++;
                continue;
            }
            if (!isKnownForm(type, object.key())) {
                unknown++;
                if (unknown <= 5) {
                    log.warn("rustfs reconcile [{}]: unrecognized key, keep as is: {}", type, object.key());
                }
                continue;
            }
            if (object.lastModified() == null || object.lastModified().isAfter(cutoff)) {
                tooYoung++;
                continue;
            }
            orphans.add(object);
        }

        double ratio = objects.isEmpty() ? 0 : (double) orphans.size() / objects.size();
        boolean aborted = ratio > abortRatio;
        int planned = Math.min(orphans.size(), deleteLimit);
        int deleted = 0;
        if (!dryRun && !aborted) {
            for (int i = 0; i < planned; i++) {
                RustFsUtil.StoredObject orphan = orphans.get(i);
                if (!rustFsUtil.delete(orphan.key(), type)) {
                    log.warn("rustfs reconcile [{}]: delete failed, retry next round: {}", type, orphan.key());
                    continue;
                }
                if ("json".equals(type)) {
                    rustFsUtil.evictContentCache(orphan.key());
                } else {
                    rustFsUtil.evictPresignCache(orphan.key(), type);
                }
                deleted++;
            }
        }

        log.info("rustfs reconcile [{}]: total={}, referenced={}, orphan={}, tooYoung={}, unknown={}, "
                        + "dryRun={}, aborted={}, planned={}, deleted={}, sample={}",
                type, objects.size(), referenced, orphans.size(), tooYoung, unknown,
                dryRun, aborted, planned, deleted, sampleKeys(orphans));
        if (aborted) {
            log.warn("rustfs reconcile [{}]: orphan ratio {} exceeds {}, deletion skipped this round",
                    type, String.format("%.2f", ratio), abortRatio);
        }
    }

    private static boolean isKnownForm(String type, String key) {
        if ("json".equals(type)) {
            return CONTENT_VERSIONED.matcher(key).find() || CONTENT_LEGACY.matcher(key).matches();
        }
        return IMAGE_KEY.matcher(key).matches();
    }

    private static List<String> sampleKeys(List<RustFsUtil.StoredObject> orphans) {
        return orphans.stream().limit(10).map(RustFsUtil.StoredObject::key).toList();
    }
}
