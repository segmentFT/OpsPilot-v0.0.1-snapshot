package com.example.opspilot.audit.web;

import com.example.opspilot.audit.domain.AuditEvent;

import java.time.Instant;
import java.util.UUID;

/**
 * 管理员审计查询接口响应。
 *
 * @param id 事件标识
 * @param actorId 操作者标识
 * @param projectId 关联项目标识
 * @param action 操作名称
 * @param resourceType 资源类型
 * @param resourceId 资源标识
 * @param detailSummary 安全详情摘要
 * @param traceId OpenTelemetry 链路标识
 * @param spanId 记录事件时的跨度标识
 * @param createdAt 事件时间
 */
public record AuditEventResponse(
        UUID id,
        UUID actorId,
        UUID projectId,
        String action,
        String resourceType,
        String resourceId,
        String detailSummary,
        String traceId,
        String spanId,
        Instant createdAt) {

    /**
     * 将内部审计事件转换为接口响应。
     *
     * @param event 内部审计事件
     * @return 面向管理员的查询响应
     */
    public static AuditEventResponse from(AuditEvent event) {
        return new AuditEventResponse(
                event.id(),
                event.actorId(),
                event.projectId(),
                event.action(),
                event.resourceType(),
                event.resourceId(),
                event.detailSummary(),
                event.traceId(),
                event.spanId(),
                event.createdAt());
    }
}
