package com.example.opspilot.agent.domain;

import java.util.List;

/**
 * Agent 与模型之间的一条协议消息。
 *
 * @param role 消息角色：system、user、assistant 或 tool
 * @param content 文本内容；assistant 工具请求可以为空
 * @param toolCallId tool 消息对应的调用标识
 * @param toolCalls assistant 消息中的工具调用列表
 */
public record AgentMessage(
        String role,
        String content,
        String toolCallId,
        List<AgentToolCall> toolCalls) {

    public AgentMessage {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public static AgentMessage system(String content) {
        return new AgentMessage("system", content, null, List.of());
    }

    public static AgentMessage user(String content) {
        return new AgentMessage("user", content, null, List.of());
    }

    public static AgentMessage assistant(String content, List<AgentToolCall> toolCalls) {
        return new AgentMessage("assistant", content, null, toolCalls);
    }

    public static AgentMessage tool(String toolCallId, String content) {
        return new AgentMessage("tool", content, toolCallId, List.of());
    }
}
