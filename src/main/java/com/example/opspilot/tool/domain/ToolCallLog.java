package com.example.opspilot.tool.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 一次 Agent 工具调用的安全审计记录。
 *
 * <p>记录只保存脱敏后的请求摘要和稳定状态，不保存完整工具参数、令牌或下游原始响应。</p>
 *
 * @param id 日志唯一标识
 * @param conversationId 关联会话标识，可以为空
 * @param toolName 工具稳定名称
 * @param requestSummary 脱敏后的请求摘要
 * @param status 调用状态
 * @param latencyMillis 工具耗时，单位为毫秒
 * @param errorMessage 安全错误摘要
 * @param traceId OpenTelemetry 链路标识，可以为空
 * @param spanId 工具调用跨度标识，可以为空
 * @param createdAt 开始调用时间
 */
public record ToolCallLog(
        UUID id,
        UUID conversationId,
        String toolName,
        String requestSummary,
        String status,
        Long latencyMillis,
        String errorMessage,
        String traceId,
        String spanId,
        Instant createdAt) {

    /**
     * 保留不显式提供链路标识的兼容构造方法。
     *
     * @param id 日志标识
     * @param conversationId 会话标识
     * @param toolName 工具名称
     * @param requestSummary 脱敏参数摘要
     * @param status 调用状态
     * @param latencyMillis 调用耗时
     * @param errorMessage 错误摘要
     * @param createdAt 创建时间
     */
    public ToolCallLog(
            UUID id,
            UUID conversationId,
            String toolName,
            String requestSummary,
            String status,
            Long latencyMillis,
            String errorMessage,
            Instant createdAt) {
        this(id, conversationId, toolName, requestSummary, status,
                latencyMillis, errorMessage, null, null, createdAt);
    }
}
