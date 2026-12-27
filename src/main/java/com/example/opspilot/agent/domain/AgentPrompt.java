package com.example.opspilot.agent.domain;

import java.util.List;

/**
 * 一次模型调用所需的完整提示词上下文。
 *
 * <p>保留问题和证据列表是为了让本地兜底实现也能生成有引用的回答，
 * 同时避免后续实现重复解析已经组装好的提示词。</p>
 *
 * @param query 用户原始问题
 * @param sources 放入上下文的知识库证据
 * @param systemPrompt 系统提示词
 * @param userPrompt 用户提示词
 */
public record AgentPrompt(
        String query,
        List<AgentSource> sources,
        String systemPrompt,
        String userPrompt) {

    /**
     * 创建不可修改的证据列表。
     */
    public AgentPrompt {
        sources = sources == null ? List.of() : List.copyOf(sources);
    }
}
