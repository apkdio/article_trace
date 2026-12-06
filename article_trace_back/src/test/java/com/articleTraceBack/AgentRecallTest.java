package com.articleTraceBack;

import com.articleTraceBack.Service.Support.AgentRecall;
import com.articleTraceBack.rpc.ArticleAgentClient;
import com.articleTraceBack.rpc.gen.MatchedArticle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** 召回入口的熔断口径：连续失败后不再等待 gRPC，成功一次即恢复。 */
@ExtendWith(MockitoExtension.class)
public class AgentRecallTest {

    @Mock
    private ArticleAgentClient agentClient;

    private AgentRecall agentRecall;

    @BeforeEach
    void setUp() {
        agentRecall = new AgentRecall(agentClient);
    }

    @Test
    public void breakerStopsCallingAgentAfterRepeatedFailures() {
        given(agentClient.isEnabled()).willReturn(true);
        given(agentClient.search(anyString(), any(), anyInt())).willReturn(null);

        for (int i = 0; i < 3; i++) {
            assertNull(agentRecall.recall("q", null));
        }
        assertNull(agentRecall.recall("q", null));

        verify(agentClient, times(3)).search(anyString(), any(), anyInt());
    }

    @Test
    public void disabledAgentIsNotCalled() {
        given(agentClient.isEnabled()).willReturn(false);

        assertNull(agentRecall.recall("q", null));

        verify(agentClient, never()).search(anyString(), any(), anyInt());
    }

    @Test
    public void saturatedPermitsFallBackImmediately() {
        given(agentClient.isEnabled()).willReturn(true);
        ReflectionTestUtils.setField(agentRecall, "permits", new Semaphore(0));

        assertNull(agentRecall.recall("q", null));

        verify(agentClient, never()).search(anyString(), any(), anyInt());
    }

    @Test
    public void successfulRecallIsReturnedAsIs() {
        given(agentClient.isEnabled()).willReturn(true);
        List<MatchedArticle> hits = List.of(MatchedArticle.newBuilder().setId(1).setSnippet("s").build());
        given(agentClient.search(anyString(), any(), anyInt())).willReturn(hits);

        assertEquals(hits, agentRecall.recall("q", null));
    }
}
