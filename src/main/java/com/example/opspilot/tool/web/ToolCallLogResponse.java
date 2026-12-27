package com.example.opspilot.tool.web;

import com.example.opspilot.tool.domain.ToolCallLog;

import java.time.Instant;
import java.util.UUID;

/**
 * 管理员工具调用日志查询响应。
 *
 * @param id 日志标识
 * @param conversationId 会话标识
 * @param toolName 工具名称
 * @param requestSummary 脱敏参数摘要
 * @param status 调用状态
 * @param latencyMillis 调用耗时
 * @param errorMessage 错误摘要
 * @param traceId OpenTelemetry 链路标识
 * @param spanId 工具调用跨度标识
 * @param createdAt 创建时间
 */
public record ToolCallLogResponse(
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
     * 将领域对象转换为查询响应。
     *
     * @param log 工具调用日志
     * @return API 响应
     */
    public static ToolCallLogResponse from(ToolCallLog log) {
        return new ToolCallLogResponse(log.id(), log.conversationId(), log.toolName(),
                log.requestSummary(), log.status(), log.latencyMillis(),
                log.errorMessage(), log.traceId(), log.spanId(), log.createdAt());
    }
}
