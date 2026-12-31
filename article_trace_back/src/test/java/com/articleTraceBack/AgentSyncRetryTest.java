package com.articleTraceBack;

import com.articleTraceBack.Service.CategoryService;
import com.articleTraceBack.Service.UserService;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.rpc.ArticleAgentClient;
import com.articleTraceBack.rpc.gen.BatchIngestReply;
import com.articleTraceBack.rpc.gen.ListIdsReply;
import com.articleTraceBack.scheduledTask.AgentSyncTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import com.articleTraceBack.constant.ArticleState;

/**
 * 批量同步的失败粒度：只有失败那一批留在 Redis 队列里重试，
 * 同一轮里已经成功的批次不再重推（手机端重推等于再算一遍 embedding）。
 */
@ExtendWith(MockitoExtension.class)
public class AgentSyncRetryTest {

    @Mock
    private ArticleAgentClient agentClient;
    @Mock
    private ArticleMapper articleMapper;
    @Mock
    private UserService userService;
    @Mock
    private CategoryService categoryService;
    @Mock
    private RustFsUtil rustFsUtil;
    @Mock
    private StringRedisTemplate redis;
    @Mock
    private SetOperations<String, String> ops;

    private AgentSyncTask task;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        task = new AgentSyncTask(agentClient, articleMapper, userService, categoryService, rustFsUtil, redis);
        ReflectionTestUtils.setField(task, "agentEnabled", true);
        ReflectionTestUtils.setField(task, "enabled", true);
        ReflectionTestUtils.setField(task, "batchSize", 2);
        ReflectionTestUtils.setField(task, "ingestKey", "agent:ingest:pending");
        ReflectionTestUtils.setField(task, "deleteKey", "agent:delete:pending");
    }

    private Article article(int id) {
        Article a = new Article();
        a.setId(id);
        a.setTitle("标题" + id);
        a.setState(ArticleState.PUBLISHED);
        a.setCreateUser(1);
        a.setContentBase("zz-test-sync");
        a.setContentVersion(1);
        a.setCreateTime(LocalDateTime.now());
        return a;
    }

    @Test
    public void onlyFailedBatchStaysInQueue() {
        given(redis.opsForSet()).willReturn(ops);
        given(ops.members("agent:ingest:pending")).willReturn(new LinkedHashSet<>(List.of("1", "2", "3")));
        given(ops.members("agent:delete:pending")).willReturn(Set.of());
        given(articleMapper.selectByIds(anyList())).willAnswer(inv -> {
            List<Integer> ids = inv.getArgument(0);
            List<Article> rows = new ArrayList<>();
            for (Integer id : ids) {
                rows.add(article(id));
            }
            return rows;
        });
        given(rustFsUtil.getContentOrNull(anyString())).willReturn("正文");
        given(agentClient.batchIngestArticles(anyList()))
                .willReturn(BatchIngestReply.newBuilder().setOk(true).build())
                .willReturn(BatchIngestReply.newBuilder().setOk(false).setMessage("timeout").build());

        task.syncPendingUpdates();

        ArgumentCaptor<Object> removed = ArgumentCaptor.forClass(Object.class);
        verify(ops, times(1)).remove(eq("agent:ingest:pending"), removed.capture(), removed.capture());
        Set<String> cleared = new LinkedHashSet<>();
        for (Object v : removed.getAllValues()) {
            cleared.add(String.valueOf(v));
        }
        assertEquals(Set.of("1", "2"), cleared, "只有第一批（成功）移出队列，第二批保留重试");
    }

    @Test
    public void readFailureSkipsArticleAndKeepsItQueued() {
        given(redis.opsForSet()).willReturn(ops);
        given(ops.members("agent:ingest:pending")).willReturn(new LinkedHashSet<>(List.of("1", "2")));
        given(ops.members("agent:delete:pending")).willReturn(Set.of());
        Article first = article(1);
        first.setContentBase("zz-test-sync-1");
        Article second = article(2);
        second.setContentBase("zz-test-sync-2");
        given(articleMapper.selectByIds(anyList())).willReturn(List.of(first, second));
        given(rustFsUtil.getContentOrNull("zz-test-sync-1_v1.json")).willReturn(null);
        given(rustFsUtil.getContentOrNull("zz-test-sync-2_v1.json")).willReturn("正文");
        given(agentClient.batchIngestArticles(anyList()))
                .willReturn(BatchIngestReply.newBuilder().setOk(true).build());

        task.syncPendingUpdates();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<com.articleTraceBack.rpc.gen.Article>> sent = ArgumentCaptor.forClass(List.class);
        verify(agentClient).batchIngestArticles(sent.capture());
        assertEquals(List.of(2), sent.getValue().stream().map(a -> (int) a.getId()).toList(),
                "读失败的文章不能发给 agent，避免空正文覆盖索引");
        ArgumentCaptor<Object> removed = ArgumentCaptor.forClass(Object.class);
        verify(ops).remove(eq("agent:ingest:pending"), removed.capture());
        assertEquals("2", String.valueOf(removed.getValue()), "读失败的 id 必须留在队列重试");
    }

    @Test
    public void fullSyncRequeuesReadFailures() {
        given(redis.opsForSet()).willReturn(ops);
        given(articleMapper.selectObjs(any())).willReturn(List.of(1));
        given(articleMapper.selectByIds(anyList())).willReturn(List.of(article(1)));
        given(rustFsUtil.getContentOrNull(anyString())).willReturn(null);
        given(agentClient.listIds()).willReturn(ListIdsReply.newBuilder().setOk(true).build());

        task.fullSync();

        verify(agentClient, never()).batchIngestArticles(anyList());
        verify(ops).add(eq("agent:ingest:pending"), eq("1"));
    }
}
