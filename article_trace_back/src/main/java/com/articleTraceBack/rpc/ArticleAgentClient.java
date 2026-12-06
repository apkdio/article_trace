package com.articleTraceBack.rpc;

import com.articleTraceBack.rpc.gen.*;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * article_trace_agent 的 gRPC 客户端封装（对应 proto/article_agent.proto）。
 * 所有方法容错：失败只记日志并返回失败态，不影响主业务。
 */
@Slf4j
@Component
public class ArticleAgentClient {

    /**
     * 超时全部可配：agent 可能跑在手机这类慢设备上，写死会让运维只能改代码。
     * 默认值与历史行为保持一致，批量入库单独放宽。
     */
    @Value("${rpc.agent.timeoutSeconds:5}")
    private long timeoutSeconds;

    /** 批量入库：每篇要切块 + embedding + 写索引，慢设备上单批可能到几十秒 */
    @Value("${rpc.agent.batchIngestTimeoutSeconds:30}")
    private long batchIngestTimeoutSeconds;

    /** 批量对账类调用（listIds）的 deadline：要遍历整份索引，比常规 RPC 慢 */
    @Value("${rpc.agent.reconcileTimeoutSeconds:60}")
    private long reconcileTimeoutSeconds;

    /** 站内搜索 deadline：用户点了就要出结果，宁可降级也不让页面等太久 */
    @Value("${rpc.agent.searchTimeoutMillis:800}")
    private long searchTimeoutMillis;

    @Value("${rpc.agent.host:localhost}")
    private String host;

    @Value("${rpc.agent.port:50051}")
    private int port;

    /** agent 总开关：关闭时不建连，所有调用直接返回失败态（主业务不受影响） */
    @Value("${rpc.agent.enabled:true}")
    private boolean enabled;

    /** Java→agent 共享密钥（agent 侧 AGENT_SHARED_KEY）；留空表示不鉴权，两侧配同一个值才生效 */
    @Value("${rpc.agent.sharedKey:}")
    private String sharedKey;

    private ManagedChannel channel;
    private ArticleAgentServiceGrpc.ArticleAgentServiceBlockingStub blockingStub;

    /** agent 是否启用（供各调用方做降级判断） */
    public boolean isEnabled() {
        return enabled;
    }

    /** 建立 gRPC channel 与 stub（agent 未启用则跳过） */
    @PostConstruct
    public void init() {
        if (!enabled) {
            log.info("article agent disabled (rpc.agent.enabled=false), skip gRPC channel init");
            return;
        }
        channel = ManagedChannelBuilder.forAddress(host, port)
                .usePlaintext()
                .build();
        ArticleAgentServiceGrpc.ArticleAgentServiceBlockingStub stub =
                ArticleAgentServiceGrpc.newBlockingStub(channel);
        boolean auth = sharedKey != null && !sharedKey.isBlank();
        if (auth) {
            stub = stub.withInterceptors(new AgentAuthInterceptor(sharedKey));
        }
        blockingStub = stub;
        log.info("ArticleAgentClient initialized: {}:{} (auth={})", host, port, auth);
    }

    /** 关闭 gRPC channel */
    @PreDestroy
    public void shutdown() {
        if (channel != null && !channel.isShutdown()) {
            channel.shutdownNow();
        }
    }

    /** 批量推送/覆盖 */
    public BatchIngestReply batchIngestArticles(List<Article> articles) {
        if (!enabled) {
            return BatchIngestReply.newBuilder().setOk(false).setMessage("agent disabled").build();
        }
        try {
            return blockingStub
                    .withDeadlineAfter(batchIngestTimeoutSeconds, TimeUnit.SECONDS)
                    .batchIngestArticles(
                            BatchIngestRequest.newBuilder().addAllArticles(articles).build());
        } catch (StatusRuntimeException e) {
            // 超时与真正报错要分开：超时说明 agent 可能还在算，下一轮重推会由 agent 的版本比对快速确认
            if (e.getStatus().getCode() == Status.Code.DEADLINE_EXCEEDED) {
                log.warn("batchIngestArticles timeout after {}s: {} article(s)",
                        batchIngestTimeoutSeconds, articles.size());
            } else {
                log.error("batchIngestArticles rpc failed: {}", e.getStatus(), e);
            }
            return BatchIngestReply.newBuilder()
                    .setOk(false).setMessage(e.getStatus().getCode().name()).build();
        } catch (Exception e) {
            log.error("batchIngestArticles rpc failed", e);
            return BatchIngestReply.newBuilder()
                    .setOk(false).setMessage(e.getMessage()).build();
        }
    }

    /** 删除若干篇文章 */
    public boolean deleteArticles(List<Long> articleIds) {
        if (articleIds == null || articleIds.isEmpty()) {
            return true;
        }
        if (!enabled) {
            return false;
        }
        try {
            DeleteReply reply = blockingStub
                    .withDeadlineAfter(timeoutSeconds, TimeUnit.SECONDS)
                    .deleteArticles(
                            DeleteRequest.newBuilder().addAllArticleIds(articleIds).build());
            return reply.getOk();
        } catch (Exception e) {
            log.error("deleteArticles rpc failed: {}", articleIds, e);
            return false;
        }
    }

    /** 检索 + LLM 流式生成答案（服务端流式，返回增量迭代器） */
    public Iterator<AskStreamChunk> askStream(AskRequest request) {
        if (!enabled) {
            return Collections.singletonList(
                    AskStreamChunk.newBuilder().setOk(false).setMessage("agent disabled").build()
            ).iterator();
        }
        try {
            return blockingStub
                    .withDeadlineAfter(timeoutSeconds * 6, TimeUnit.SECONDS)
                    .ask(request);
        } catch (Exception e) {
            log.error("askStream rpc failed", e);
            return Collections.singletonList(
                    AskStreamChunk.newBuilder().setOk(false).setMessage(e.getMessage()).build()
            ).iterator();
        }
    }

    /** 列出会话（可选按 sessionIds 过滤，空则返回全部） */
    public ListSessionsReply listSessions(List<String> sessionIds) {
        if (!enabled) {
            return ListSessionsReply.newBuilder().setOk(false).setMessage("agent disabled").build();
        }
        try {
            ListSessionsRequest.Builder builder = ListSessionsRequest.newBuilder();
            if (sessionIds != null && !sessionIds.isEmpty()) {
                builder.addAllSessionIds(sessionIds);
            }
            return blockingStub
                    .withDeadlineAfter(timeoutSeconds, TimeUnit.SECONDS)
                    .listSessions(builder.build());
        } catch (Exception e) {
            log.error("listSessions rpc failed", e);
            return ListSessionsReply.newBuilder().setOk(false).setMessage(e.getMessage()).build();
        }
    }

    /** 获取会话历史消息（limit<=0 表示全部） */
    public GetSessionMessagesReply getSessionMessages(String sessionId, int limit) {
        if (!enabled) {
            return GetSessionMessagesReply.newBuilder().setOk(false).setMessage("agent disabled").build();
        }
        try {
            GetSessionMessagesRequest.Builder builder =
                    GetSessionMessagesRequest.newBuilder().setSessionId(sessionId);
            if (limit > 0) {
                builder.setLimit(limit);
            }
            return blockingStub
                    .withDeadlineAfter(timeoutSeconds, TimeUnit.SECONDS)
                    .getSessionMessages(builder.build());
        } catch (Exception e) {
            log.error("getSessionMessages rpc failed: {}", sessionId, e);
            return GetSessionMessagesReply.newBuilder().setOk(false).setMessage(e.getMessage()).build();
        }
    }

    /** 删除会话 */
    public DeleteSessionReply deleteSession(String sessionId) {
        if (!enabled) {
            return DeleteSessionReply.newBuilder().setOk(false).setMessage("agent disabled").build();
        }
        try {
            return blockingStub
                    .withDeadlineAfter(timeoutSeconds, TimeUnit.SECONDS)
                    .deleteSession(DeleteSessionRequest.newBuilder().setSessionId(sessionId).build());
        } catch (Exception e) {
            log.error("deleteSession rpc failed: {}", sessionId, e);
            return DeleteSessionReply.newBuilder().setOk(false).setMessage(e.getMessage()).build();
        }
    }

    /**
     * 站内搜索（只召回，不生成）。
     *
     * <p>deadline 比常规 RPC 短：用户点了搜索就要看到结果，超时后由调用方降级为标题匹配。</p>
     *
     * @return 命中文章（按相关性降序）；未启用、超时或失败时返回 null，交给调用方降级
     */
    public List<MatchedArticle> search(String query, Integer categoryId, int topK) {
        if (!enabled || blockingStub == null) {
            return null;
        }
        try {
            SearchReply reply = blockingStub
                    .withDeadlineAfter(searchTimeoutMillis, TimeUnit.MILLISECONDS)
                    .search(SearchRequest.newBuilder()
                            .setQuery(query)
                            .setCategoryId(categoryId == null ? 0 : categoryId)
                            .setTopK(topK)
                            .build());
            if (!reply.getOk()) {
                log.warn("agent search failed: {}", reply.getMessage());
                return null;
            }
            return reply.getArticlesList();
        } catch (Exception e) {
            log.warn("agent search rpc failed: {}", e.getMessage());
            return null;
        }
    }

    /** 健康/统计 */
    public HealthReply health() {
        if (!enabled) {
            return HealthReply.newBuilder().setOk(false).build();
        }
        try {
            return blockingStub
                    .withDeadlineAfter(timeoutSeconds, TimeUnit.SECONDS)
                    .health(HealthRequest.newBuilder().build());
        } catch (Exception e) {
            log.error("health rpc failed", e);
            return HealthReply.newBuilder().setOk(false).build();
        }
    }

    /**
     * 列出 agent 侧已索引的文章 id（供全量对账清理幽灵条目）。
     *
     * <p>deadline 放宽：这是批量对账调用，agent 要遍历整份索引的 metadata，比常规单条 RPC 慢。</p>
     */
    public ListIdsReply listIds() {
        if (!enabled) {
            return ListIdsReply.newBuilder().setOk(false).setMessage("agent disabled").build();
        }
        try {
            return blockingStub
                    .withDeadlineAfter(reconcileTimeoutSeconds, TimeUnit.SECONDS)
                    .listIds(ListIdsRequest.newBuilder().build());
        } catch (Exception e) {
            log.error("listIds rpc failed", e);
            return ListIdsReply.newBuilder().setOk(false).setMessage(e.getMessage()).build();
        }
    }
}
