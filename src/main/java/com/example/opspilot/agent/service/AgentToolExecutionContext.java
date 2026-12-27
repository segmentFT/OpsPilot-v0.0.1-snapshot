package com.example.opspilot.agent.service;

import org.springframework.security.core.Authentication;

import java.util.UUID;

/**
 * 工具执行所需的请求上下文。
 *
 * @param authentication 当前用户身份
 * @param projectId 当前项目
 * @param conversationId 当前会话，可为空
 * @param toolCallId 模型生成的工具调用标识
 */
public record AgentToolExecutionContext(
        Authentication authentication,
        UUID projectId,
        UUID conversationId,
        String toolCallId) {
}
