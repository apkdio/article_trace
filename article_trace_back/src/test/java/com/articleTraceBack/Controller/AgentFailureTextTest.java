package com.articleTraceBack.Controller;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** agent 回「未启用」时不要拼成「失败：未启用」；空原因只留前缀。 */
public class AgentFailureTextTest {

    @Test
    public void keepsDisabledMessageAsIs() {
        assertEquals("AI 助手未启用",
                AgentController.agentFailureText("获取会话列表失败", "AI 助手未启用"));
    }

    @Test
    public void prefixesRealFailures() {
        assertEquals("获取会话列表失败：rpc timeout",
                AgentController.agentFailureText("获取会话列表失败", "rpc timeout"));
    }

    @Test
    public void blankMessageFallsBackToPrefix() {
        assertEquals("删除会话失败", AgentController.agentFailureText("删除会话失败", "  "));
    }
}
