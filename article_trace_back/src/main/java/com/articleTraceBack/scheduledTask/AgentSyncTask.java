package com.articleTraceBack.scheduledTask;

import com.articleTraceBack.constant.RedisKeys;
import com.articleTraceBack.Service.CategoryService;
import com.articleTraceBack.Service.UserService;
import com.articleTraceBack.Utils.ArticleContentKeys;
import com.articleTraceBack.Utils.RichTextCleaner;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.Category;
import com.articleTraceBack.pojo.User;
import com.articleTraceBack.rpc.ArticleAgentClient;
import com.articleTraceBack.rpc.ArticleProtoMapper;
import com.articleTraceBack.rpc.gen.BatchIngestReply;
import com.articleTraceBack.rpc.gen.ListIdsReply;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.articleTraceBack.constant.ArticleState;

/**
 * 知识库定时同步任务：每 5 分钟读 Redis 待处理 id 批量推送到 agent（成功后清空，失败保留重试）。
 * 每天凌晨 1 点全量对账：重推已发布文章（幂等覆盖），并按索引清单清理幽灵条目。
 */
@Slf4j
@Component
@EnableScheduling
public class AgentSyncTask {

    private final ArticleAgentClient agentClient;
    private final ArticleMapper articleMapper;
    private final UserService userService;
    private final CategoryService categoryService;
    private final RustFsUtil rustFsUtil;
    @Qualifier("stringRedisTemplateArticle")
    private final StringRedisTemplate stringRedisTemplateArticle;

    /** 同一任务的并发拦板：调度池不是单线程后，上一轮没跑完时下一轮要直接跳过 */
    private final java.util.concurrent.atomic.AtomicBoolean syncRunning =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private final java.util.concurrent.atomic.AtomicBoolean fullSyncRunning =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    @Value("${rpc.agent.enabled:true}")
    private boolean agentEnabled;
    @Value("${rpc.agent.sync.enabled:true}")
    private boolean enabled;
    @Value("${rpc.agent.sync.batchSize:100}")
    private int batchSize;
    @Value("${rpc.agent.sync.ingestKey:" + RedisKeys.AGENT_INGEST_SET + "}")
    private String ingestKey;
    @Value("${rpc.agent.sync.deleteKey:" + RedisKeys.AGENT_DELETE_SET + "}")
    private String deleteKey;

    public AgentSyncTask(ArticleAgentClient agentClient, ArticleMapper articleMapper,
                         @Lazy UserService userService, CategoryService categoryService,
                         RustFsUtil rustFsUtil,
                         @Qualifier("stringRedisTemplateArticle") StringRedisTemplate stringRedisTemplateArticle) {
        this.agentClient = agentClient;
        this.articleMapper = articleMapper;
        this.userService = userService;
        this.categoryService = categoryService;
        this.rustFsUtil = rustFsUtil;
        this.stringRedisTemplateArticle = stringRedisTemplateArticle;
    }

    /** 增量同步：批量读取 Redis 待处理 id 推送给 agent（每 5 分钟） */
    @Scheduled(cron = "${rpc.agent.sync.cron:0 */5 * * * ?}")
    public void syncPendingUpdates() {
        if (!agentEnabled || !enabled) {
            return;
        }
        // 防御性拦截：Spring 默认在本次执行完才排下一次，正常不会重叠；
        // 改用 fixedRate 或自定义调度器时，这里的 CAS 能保证同一任务不被并发执行
        if (!syncRunning.compareAndSet(false, true)) {
            log.warn("agent sync: previous run still in progress, skip this tick");
            return;
        }
        try {
            doSyncPendingUpdates();
        } catch (Exception e) {
            log.error("agent sync task failed", e);
        } finally {
            syncRunning.set(false);
        }
    }

    private void doSyncPendingUpdates() {
            Set<String> ingestIds = stringRedisTemplateArticle.opsForSet().members(ingestKey);
            Set<String> deleteIds = stringRedisTemplateArticle.opsForSet().members(deleteKey);
        if (deleteIds != null && ingestIds != null && ingestIds.isEmpty() && deleteIds.isEmpty()) {
            return;
        }

        // 1. 先处理删除（下架/删除的文章）
        if (deleteIds != null && !deleteIds.isEmpty()) {
            List<Long> ids = toLongList(deleteIds);
            if (agentClient.deleteArticles(ids)) {
                stringRedisTemplateArticle.opsForSet().remove(deleteKey, deleteIds.toArray(new Object[0]));
                log.info("agent sync: deleted {} article(s) from knowledge base", ids.size());
            } else {
                log.warn("agent sync: delete failed, {} id(s) kept for retry", ids.size());
            }
        }

        // 2. 再处理入库/更新（已发布的文章），按批次上限分批推送
            // 只把成功的 id 移出队列：一批超时/失败不该让前面已入库的再推一遍
        if (ingestIds != null && !ingestIds.isEmpty()) {
            List<Integer> ids = toIntList(ingestIds);
            Set<Integer> failed = ingestInBatches(ids);
            List<String> done = new ArrayList<>();
            for (Integer id : ids) {
                if (!failed.contains(id)) {
                    done.add(String.valueOf(id));
                }
            }
            if (!done.isEmpty()) {
                stringRedisTemplateArticle.opsForSet().remove(ingestKey, done.toArray(new Object[0]));
                log.info("agent sync: cleared {} pending ingest id(s)", done.size());
            }
            if (!failed.isEmpty()) {
                log.warn("agent sync: {} id(s) failed, kept for retry", failed.size());
            }
        }
    }

    /**
     * 全量对账：每天凌晨 1 点，把全部已发布文章重新推送一遍（幂等覆盖，兜底增量同步的丢失），
     * 再按 agent 侧索引清单删掉库里已不是「已发布」的幽灵条目。
     *
     * <p><b>顺序要紧</b>：先取索引清单，推送完之后**重取** alive 集再对账。反过来的话
     * （先快照 alive、再耗时推送、最后对账），窗口内刚被审核通过并入库的文章不在 alive 快照里，
     * 会被当成幽灵删掉——窗口等于全量推送耗时，大库可达分钟级。现在的顺序让窗口内的新增
     * 只可能「漏删」（下一轮再收），不会误删。</p>
     */
    @Scheduled(cron = "${rpc.agent.sync.fullSyncCron:0 0 1 * * ?}")
    public void fullSync() {
        if (!agentEnabled || !enabled) {
            return;
        }
        if (!fullSyncRunning.compareAndSet(false, true)) {
            log.warn("full sync: previous run still in progress, skip this tick");
            return;
        }
        try {
            doFullSync();
        } catch (Exception e) {
            log.error("full sync failed", e);
        } finally {
            fullSyncRunning.set(false);
        }
    }

    private void doFullSync() {
            ListIdsReply indexed = agentClient.listIds();
            if (!indexed.getOk()) {
                log.warn("full sync: listIds failed, skip ghost cleanup: {}", indexed.getMessage());
            }
            List<Integer> ids = publishedIds();
            if (!ids.isEmpty()) {
                Set<Integer> failed = ingestInBatches(ids);
                if (!failed.isEmpty()) {
                    stringRedisTemplateArticle.opsForSet().add(ingestKey,
                            failed.stream().map(String::valueOf).toArray(String[]::new));
                    log.warn("full sync: {} published article(s) failed, queued for retry", failed.size());
                }
                log.info("full sync: processed {} published article(s)", ids.size());
            }
            // 就算一篇已发布都没有，也要走清理——库里清空而索引里全是幽灵正是这种情形
            if (indexed.getOk()) {
                cleanupGhostIndexes(indexed);
            }
    }

    /** 全部「已发布」文章的 id（只取 id 列，不需要整行） */
    private List<Integer> publishedIds() {
        QueryWrapper<Article> wrapper = new QueryWrapper<>();
        wrapper.select("id").eq("state", 1);
        List<Integer> ids = new ArrayList<>();
        for (Object value : articleMapper.selectObjs(wrapper)) {
            if (value instanceof Number number) {
                ids.add(number.intValue());
            }
        }
        return ids;
    }

    /** 按 agent 侧索引清单清掉库里已不是「已发布」的幽灵条目（alive 集在对账前现取） */
    private void cleanupGhostIndexes(ListIdsReply indexed) {
        Set<Long> alive = new HashSet<>();
        for (Integer id : publishedIds()) {
            alive.add(id.longValue());
        }
        List<Long> ghosts = new ArrayList<>();
        for (long indexedId : indexed.getArticleIdsList()) {
            if (!alive.contains(indexedId)) {
                ghosts.add(indexedId);
            }
        }
        if (ghosts.isEmpty()) {
            return;
        }
        boolean ok = agentClient.deleteArticles(ghosts);
        log.info("full sync: ghost cleanup removed {} stale index id(s), ok={}", ghosts.size(), ok);
    }

    /**
     * 按 batchSize 分批构造并推送文章，返回**失败**的 article id。
     *
     * <p>不再返回「整体是否成功」：一批超时不该把同批之前已成功入库的 id 留在队列里重推，
     * 手机端一次重推就要重新 embedding + 重建 BM25。</p>
     */
    private Set<Integer> ingestInBatches(List<Integer> ids) {
        int size = batchSize > 0 ? batchSize : 100;
        Set<Integer> failed = new HashSet<>();
        int totalBatches = (ids.size() + size - 1) / size;
        for (int i = 0; i < ids.size(); i += size) {
            List<Integer> batch = ids.subList(i, Math.min(i + size, ids.size()));
            BuildResult built = buildProtoArticles(batch);
            failed.addAll(built.failedIds());
            List<com.articleTraceBack.rpc.gen.Article> protoArticles = built.articles();
            if (protoArticles.isEmpty()) {
                // 没有可推送文章：已删除/未发布的视为完成；读失败的 id 已记入 failed，保留重试
                continue;
            }
            long start = System.currentTimeMillis();
            BatchIngestReply reply = agentClient.batchIngestArticles(protoArticles);
            if (reply.getOk()) {
                // 带上 agent 回执：幂等跳过时这里会是 skipped=N，运维据此确认重推已收敛
                String detail = reply.getMessage().trim();
                log.info("agent sync: ingested {} article(s) (batch {}/{}){}",
                        protoArticles.size(), i / size + 1, totalBatches,
                        detail.isEmpty() ? "" : ", " + detail);
                continue;
            }
            log.warn("agent sync: ingest batch {}/{} failed after {}ms: {}",
                    i / size + 1, totalBatches, System.currentTimeMillis() - start, reply.getMessage());
            Set<Integer> sent = new HashSet<>();
            for (com.articleTraceBack.rpc.gen.Article a : protoArticles) {
                sent.add((int) a.getId());
            }
            for (Integer id : batch) {
                if (sent.contains(id)) {
                    failed.add(id);
                }
            }
        }
        return failed;
    }

    /** 构造结果：articles 可推送；failedIds 读取/构造失败，调用方保留重试。 */
    private record BuildResult(List<com.articleTraceBack.rpc.gen.Article> articles, Set<Integer> failedIds) {
    }

    /**
     * 批量读取文章并构造 proto 消息（只推已发布状态）。
     */
    private BuildResult buildProtoArticles(List<Integer> ids) {
        List<com.articleTraceBack.rpc.gen.Article> result = new ArrayList<>();
        Set<Integer> failedIds = new HashSet<>();
        if (ids.isEmpty()) {
            return new BuildResult(result, failedIds);
        }
        List<Article> articles = articleMapper.selectByIds(ids);
        for (Article a : articles) {
            if (a.getState() == null || a.getState() != ArticleState.PUBLISHED) {
                continue;
            }
            try {
                // 与回显保持一致：正文出库先清洗，别把脚本混进知识库索引
                String content = rustFsUtil.getContentOrNull(ArticleContentKeys.key(a));
                if (content == null) {
                    log.warn("build proto article skipped: content read failed, articleId={}", a.getId());
                    failedIds.add(a.getId());
                    continue;
                }
                content = RichTextCleaner.cleanToSafeHtml(content);
                String authorName = null;
                User author = userService.findUserById(a.getCreateUser());
                if (author != null) {
                    authorName = author.getNickname();
                }
                String categoryName = null;
                if (a.getCategoryId() != null) {
                    Category category = categoryService.findById(a.getCategoryId());
                    if (category != null) {
                        categoryName = category.getCategoryName();
                    }
                }
                String coverUrl = null;
                if (a.getCoverImg() != null && !a.getCoverImg().isEmpty()) {
                    coverUrl = rustFsUtil.getPciUrl(a.getCoverImg());
                }
                result.add(ArticleProtoMapper.toProto(a, content, authorName, categoryName, coverUrl));
            } catch (Exception e) {
                failedIds.add(a.getId());
                log.warn("build proto article failed: articleId={}", a.getId(), e);
            }
        }
        return new BuildResult(result, failedIds);
    }

    private List<Long> toLongList(Set<String> ids) {
        List<Long> result = new ArrayList<>();
        for (String id : ids) {
            try {
                result.add(Long.parseLong(id));
            } catch (NumberFormatException e) {
                log.warn("invalid article id in redis: {}", id);
            }
        }
        return result;
    }

    private List<Integer> toIntList(Set<String> ids) {
        List<Integer> result = new ArrayList<>();
        for (String id : ids) {
            try {
                result.add(Integer.parseInt(id));
            } catch (NumberFormatException e) {
                log.warn("invalid article id in redis: {}", id);
            }
        }
        return result;
    }
}
