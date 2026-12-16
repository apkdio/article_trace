package com.articleTraceBack.Controller;

import com.articleTraceBack.Service.AgentSessionService;
import com.articleTraceBack.exception.BusinessException;
import com.articleTraceBack.Utils.CurrentUser;
import com.articleTraceBack.pojo.AgentAskRequest;
import com.articleTraceBack.pojo.AgentChatMessage;
import com.articleTraceBack.pojo.AgentMatchedArticle;
import com.articleTraceBack.pojo.AgentSession;
import com.articleTraceBack.pojo.Result;
import com.articleTraceBack.rpc.ArticleAgentClient;
import com.articleTraceBack.rpc.gen.AskRequest;
import com.articleTraceBack.rpc.gen.AskStreamChunk;
import com.articleTraceBack.rpc.gen.ChatMessage;
import com.articleTraceBack.rpc.gen.DeleteSessionReply;
import com.articleTraceBack.rpc.gen.GetSessionMessagesReply;
import com.articleTraceBack.rpc.gen.HealthReply;
import com.articleTraceBack.rpc.gen.ListSessionsReply;
import com.articleTraceBack.rpc.gen.MatchedArticle;
import com.articleTraceBack.rpc.gen.SessionSummary;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.articleTraceBack.annotation.AllowAnonymous;

/**
 * 检索问答 / 会话管理 / agent 健康探活接口。
 * 问答走 SSE 流式转发；会话历史由 agent 侧持久化，归属索引由 {@link AgentSessionService} 维护。
 */
@Slf4j
@RestController
@RequestMapping("/agent")
public class AgentController {

    private final ArticleAgentClient agentClient;
    private final AgentSessionService agentSessionService;
    private final ExecutorService askExecutor = Executors.newCachedThreadPool();

    public AgentController(ArticleAgentClient agentClient, AgentSessionService agentSessionService) {
        this.agentClient = agentClient;
        this.agentSessionService = agentSessionService;
    }

    /**
     * 检索 + LLM 问答（SSE 流式）。
     * 事件序列：session（会话 ID，首条）→ articles（命中文章，可选）→ 多个 delta（答案增量）→ done / error。
     */
    @PostMapping(value = "/ask", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter ask(@RequestBody AgentAskRequest req) {
        SseEmitter emitter = new SseEmitter(120_000L);
        // 参数错误也在 SSE 通道里回：这个接口声明的就是 text/event-stream，
        // 抛异常会让调用方收到一个 JSON 兜底文案，前端还得为它单写一套解析
        if (req == null || req.getQuery() == null || req.getQuery().isBlank()) {
            askExecutor.execute(() -> sendError(emitter, "问题（query）不能为空！"));
            return emitter;
        }
        // 在同步线程取用户身份（异步线程里 ThreadLocal 已清理）
        String userId = currentUserId();
        // 续聊必须是自己的会话：别人的 sessionId 一旦转发，下面的 remember 会把它绑到调用者名下，
        // 连后续 messages / delete 的 owns 校验都会放行，等于整条会话被人接管
        if (userId == null || (req.getSessionId() != null && !req.getSessionId().isBlank()
                && !agentSessionService.owns(userId, req.getSessionId()))) {
            askExecutor.execute(() -> sendError(emitter, "会话不存在或无权访问！"));
            return emitter;
        }
        askExecutor.execute(() -> streamAsk(emitter, req, userId));
        return emitter;
    }

    /** 列出当前用户的会话（按更新时间倒序） */
    @GetMapping("/sessions")
    public Result<List<AgentSession>> listSessions() {
        String userId = currentUserId();
        if (!agentClient.isEnabled()) {
            throw new BusinessException("AI 助手未启用");
        }
        List<String> sessionIds = agentSessionService.listSessionIds(userId);
        if (sessionIds.isEmpty()) {
            return Result.success(Collections.emptyList());
        }
        ListSessionsReply reply = agentClient.listSessions(sessionIds);
        if (!reply.getOk()) {
            throw new BusinessException(agentFailureText("获取会话列表失败", reply.getMessage()));
        }
        List<AgentSession> sessions = new ArrayList<>();
        for (SessionSummary s : reply.getSessionsList()) {
            AgentSession as = new AgentSession();
            as.setSessionId(s.getSessionId());
            as.setTitle(s.getTitle());
            as.setMessageCount(s.getMessageCount());
            as.setUpdatedAt(s.getUpdatedAt());
            sessions.add(as);
        }
        return Result.success(sessions);
    }

    /** 获取指定会话的历史消息 */
    @GetMapping("/sessions/{sessionId}/messages")
    public Result<List<AgentChatMessage>> getSessionMessages(
            @PathVariable String sessionId,
            @RequestParam(required = false, defaultValue = "0") int limit) {
        String userId = currentUserId();
        if (!agentClient.isEnabled()) {
            throw new BusinessException("AI 助手未启用");
        }
        if (!agentSessionService.owns(userId, sessionId)) {
            throw new BusinessException("会话不存在或无权访问！");
        }
        GetSessionMessagesReply reply = agentClient.getSessionMessages(sessionId, limit);
        if (!reply.getOk()) {
            throw new BusinessException(agentFailureText("获取会话消息失败", reply.getMessage()));
        }
        List<AgentChatMessage> messages = new ArrayList<>();
        for (ChatMessage m : reply.getMessagesList()) {
            AgentChatMessage am = new AgentChatMessage();
            am.setRole(m.getRole());
            am.setContent(m.getContent());
            am.setTs(m.getTs());
            messages.add(am);
        }
        return Result.success(messages);
    }

    /** 删除指定会话 */
    @DeleteMapping("/sessions/{sessionId}")
    public Result<String> deleteSession(@PathVariable String sessionId) {
        String userId = currentUserId();
        if (!agentClient.isEnabled()) {
            throw new BusinessException("AI 助手未启用");
        }
        if (!agentSessionService.owns(userId, sessionId)) {
            throw new BusinessException("会话不存在或无权访问！");
        }
        DeleteSessionReply reply = agentClient.deleteSession(sessionId);
        if (!reply.getOk()) {
            throw new BusinessException(agentFailureText("删除会话失败", reply.getMessage()));
        }
        agentSessionService.forget(userId, sessionId);
        return Result.success();
    }

    /** agent 明确回「未启用」时原样透出，别再拼成「获取会话列表失败：AI 助手未启用」 */
    static String agentFailureText(String prefix, String agentMessage) {
        if (agentMessage == null || agentMessage.isBlank()) {
            return prefix;
        }
        if (agentMessage.contains("未启用")) {
            return agentMessage;
        }
        return prefix + "：" + agentMessage;
    }

    /** agent 健康与入库统计（未启用时只回 enabled=false） */
    @AllowAnonymous
    @GetMapping("/health")
    public Result<Map<String, Object>> health() {
        Map<String, Object> data = new HashMap<>();
        data.put("enabled", agentClient.isEnabled());
        if (!agentClient.isEnabled()) {
            data.put("ok", false);
            return Result.success(data);
        }
        HealthReply reply = agentClient.health();
        data.put("ok", reply.getOk());
        data.put("articleCount", reply.getArticleCount());
        data.put("chunkCount", reply.getChunkCount());
        data.put("chatModel", reply.getChatModel());
        data.put("embeddingModel", reply.getEmbeddingModel());
        return Result.success(data);
    }

    /** 关闭问答线程池 */
    @PreDestroy
    public void shutdown() {
        askExecutor.shutdownNow();
    }

    /** 消费 agent 的流式响应，按 session / articles / delta 事件逐段推给前端 */
    private void streamAsk(SseEmitter emitter, AgentAskRequest req, String userId) {
        if (!agentClient.isEnabled()) {
            sendError(emitter, "AI 助手未启用");
            return;
        }
        try {
            Iterator<AskStreamChunk> chunks = agentClient.askStream(buildRequest(req));
            String sessionId = null;
            while (chunks.hasNext()) {
                AskStreamChunk chunk = chunks.next();
                if (!chunk.getOk()) {
                    emitter.send(SseEmitter.event().name("error").data(chunk.getMessage()));
                    emitter.complete();
                    return;
                }
                // 首条 chunk 携带会话 ID：记录映射并转发给前端复用
                if (sessionId == null && chunk.getSessionId() != null && !chunk.getSessionId().isBlank()) {
                    sessionId = chunk.getSessionId();
                    agentSessionService.remember(userId, sessionId);
                    emitter.send(SseEmitter.event().name("session").data(sessionId));
                }
                if (chunk.getArticlesCount() > 0) {
                    emitter.send(SseEmitter.event().name("articles")
                            .data(toArticles(chunk.getArticlesList())));
                }
                if (chunk.getDelta() != null && !chunk.getDelta().isEmpty()) {
                    emitter.send(SseEmitter.event().name("delta").data(chunk.getDelta()));
                }
            }
            emitter.send(SseEmitter.event().name("done").data(""));
            emitter.complete();
        } catch (Exception e) {
            log.error("agent ask stream failed: userId={}, sessionId={}", userId, req.getSessionId(), e);
            sendError(emitter, e.getMessage());
        }
    }

    /** 发一条 error 事件并结束流：提前拦截的失败也走 SSE 通道，前端只需一套处理 */
    private void sendError(SseEmitter emitter, String message) {
        try {
            emitter.send(SseEmitter.event().name("error").data(message));
        } catch (Exception ignored) {
        }
        emitter.complete();
    }

    /** 组装 gRPC 请求（query / sessionId / categoryId / topK） */
    private AskRequest buildRequest(AgentAskRequest req) {
        AskRequest.Builder builder = AskRequest.newBuilder().setQuery(req.getQuery());
        if (req.getSessionId() != null && !req.getSessionId().isBlank()) {
            builder.setSessionId(req.getSessionId());
        }
        if (req.getCategoryId() != null) {
            builder.setCategoryId(req.getCategoryId());
        }
        if (req.getTopK() != null) {
            builder.setTopK(req.getTopK());
        }
        return builder.build();
    }

    /** proto 命中文章 → 前端展示对象 */
    private List<AgentMatchedArticle> toArticles(List<MatchedArticle> list) {
        List<AgentMatchedArticle> result = new ArrayList<>();
        for (MatchedArticle m : list) {
            AgentMatchedArticle a = new AgentMatchedArticle();
            a.setId(m.getId());
            a.setTitle(m.getTitle());
            a.setCategoryName(m.getCategoryName());
            a.setSnippet(m.getSnippet());
            a.setScore(m.getScore());
            result.add(a);
        }
        return result;
    }

    /** 从 ThreadLocal 取当前登录用户 id（TokenCheck 已校验登录） */
    private String currentUserId() {
        return String.valueOf(CurrentUser.require().id());
    }
}
