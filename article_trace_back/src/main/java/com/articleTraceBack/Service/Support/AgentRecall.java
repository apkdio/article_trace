package com.articleTraceBack.Service.Support;

import com.articleTraceBack.rpc.ArticleAgentClient;
import com.articleTraceBack.rpc.gen.MatchedArticle;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 站内搜索的召回入口：调 agent 的 Search，连续失败后短暂熔断，期间直接返回 null 让调用方降级。
 * 只管「能不能召回、召回什么」，回表与展示由 Service 负责。
 */
@Slf4j
@Component
public class AgentRecall {

    /** 召回上限：分页在内存里做，再多前端也翻不到 */
    private static final int TOP_K = 50;
    /** 连续失败多少次判定 agent 不可用 */
    private static final int BREAKER_THRESHOLD = 3;
    /** 熔断时长：期间不再等 gRPC 超时 */
    private static final long BREAKER_OPEN_MS = 30_000L;
    /** 并发闸门：超了立刻降级，不让请求在 Tomcat 线程里排队等手机 */
    private static final int MAX_CONCURRENT_SEARCHES = 4;

    private final ArticleAgentClient agentClient;
    private final AtomicInteger consecutiveFailures = new AtomicInteger();
    private final Semaphore permits = new Semaphore(MAX_CONCURRENT_SEARCHES);
    private volatile long openUntil = 0L;

    public AgentRecall(ArticleAgentClient agentClient) {
        this.agentClient = agentClient;
    }

    /** @return 命中文章（按相关性降序）；agent 关闭、熔断中、并发已满或调用失败时返回 null */
    public List<MatchedArticle> recall(String query, Integer categoryId) {
        if (!agentClient.isEnabled() || System.currentTimeMillis() < openUntil) {
            return null;
        }
        if (!permits.tryAcquire()) {
            return null;
        }
        try {
            List<MatchedArticle> hits = agentClient.search(query, categoryId, TOP_K);
            if (hits == null) {
                recordFailure();
                return null;
            }
            consecutiveFailures.set(0);
            openUntil = 0L;
            return hits;
        } finally {
            permits.release();
        }
    }

    private void recordFailure() {
        if (consecutiveFailures.incrementAndGet() < BREAKER_THRESHOLD) {
            return;
        }
        consecutiveFailures.set(0);
        openUntil = System.currentTimeMillis() + BREAKER_OPEN_MS;
        log.warn("agent recall unavailable, fall back to title match for {}ms", BREAKER_OPEN_MS);
    }
}
