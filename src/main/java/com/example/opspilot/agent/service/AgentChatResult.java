package com.example.opspilot.agent.service;

import com.example.opspilot.agent.domain.AgentToolCall;

import java.util.List;

/**
 * 模型客户端或本地兜底逻辑生成的回答结果。
 *
 * @param content 回答正文
 * @param model 使用的模型名称或本地兜底标识
 * @param fallbackUsed 是否使用本地兜底逻辑
 * @param promptTokens 输入 token 数；模型未返回用量时为空
 * @param completionTokens 输出 token 数；模型未返回用量时为空
 * @param totalTokens 总 token 数；模型未返回用量时为空
 * @param toolCalls 模型请求执行的工具调用
 */
public record AgentChatResult(
        String content,
        String model,
        boolean fallbackUsed,
        Integer promptTokens,
        Integer completionTokens,
        Integer totalTokens,
        List<AgentToolCall> toolCalls) {

    public AgentChatResult {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    /**
     * 兼容已有调用方的三参数构造方法。
     *
     * @param content 回答正文
     * @param model 模型名称
     * @param fallbackUsed 是否使用本地兜底
     */
    public AgentChatResult(String content, String model, boolean fallbackUsed) {
        this(content, model, fallbackUsed, null, null, null, List.of());
    }

    /**
     * 兼容已有调用方的六参数构造方法。
     */
    public AgentChatResult(
            String content,
            String model,
            boolean fallbackUsed,
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens) {
        this(content, model, fallbackUsed, promptTokens, completionTokens, totalTokens, List.of());
    }

}
