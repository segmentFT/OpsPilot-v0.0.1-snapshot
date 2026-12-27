package com.example.opspilot.agent.domain;

import java.util.List;

/**
 * 一次模型调用请求及其已经累积的消息历史。
 *
 * @param prompt 初始问题和知识库上下文
 * @param messages 发给模型的完整消息序列
 * @param tools 本次调用允许模型使用的工具目录
 */
public record AgentChatRequest(
        AgentPrompt prompt,
        List<AgentMessage> messages,
        List<AgentToolSpec> tools) {

    public AgentChatRequest {
        messages = messages == null ? List.of() : List.copyOf(messages);
        tools = tools == null ? List.of() : List.copyOf(tools);
    }

    public static AgentChatRequest initial(AgentPrompt prompt, List<AgentToolSpec> tools) {
        return new AgentChatRequest(
                prompt,
                List.of(
                        AgentMessage.system(prompt.systemPrompt()),
                        AgentMessage.user(prompt.userPrompt())),
                tools);
    }

    public AgentChatRequest append(AgentMessage... additions) {
        List<AgentMessage> next = new java.util.ArrayList<>(messages);
        java.util.Collections.addAll(next, additions);
        return new AgentChatRequest(prompt, next, tools);
    }
}
