package com.example.opspilot.audit.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 关键业务行为审计事件。
 *
 * <p>审计详情只保存经过长度限制的安全摘要，不保存密码、令牌、完整工具参数或模型内部思维链。</p>
 *
 * @param id 事件唯一标识
 * @param actorId 执行操作的用户标识；系统任务可以为空
 * @param projectId 关联项目标识；系统级事件可以为空
 * @param action 稳定的操作名称
 * @param resourceType 被操作资源类型
 * @param resourceId 被操作资源标识
 * @param detailSummary 面向审计查询的安全摘要
 * @param traceId 关联 OpenTelemetry 链路标识，可以为空
 * @param spanId 记录事件时的 OpenTelemetry 跨度标识，可以为空
 * @param createdAt 事件发生时间
 */
public record AuditEvent(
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
     * 保留不显式提供链路标识的项目审计构造方法。
     *
     * @param id 事件唯一标识
     * @param actorId 操作者标识
     * @param projectId 项目标识
     * @param action 操作名称
     * @param resourceType 资源类型
     * @param resourceId 资源标识
     * @param detailSummary 安全摘要
     * @param createdAt 创建时间
     */
    public AuditEvent(
            UUID id,
            UUID actorId,
            UUID projectId,
            String action,
            String resourceType,
            String resourceId,
            String detailSummary,
            Instant createdAt) {
        this(id, actorId, projectId, action, resourceType, resourceId,
                detailSummary, null, null, createdAt);
    }

    /**
     * 保留未关联项目的七参数构造方法，兼容系统级审计事件和已有测试。
     *
     * @param id 事件唯一标识
     * @param actorId 操作者标识
     * @param action 操作名称
     * @param resourceType 资源类型
     * @param resourceId 资源标识
     * @param detailSummary 安全摘要
     * @param createdAt 创建时间
     */
    public AuditEvent(
            UUID id,
            UUID actorId,
            String action,
            String resourceType,
            String resourceId,
            String detailSummary,
            Instant createdAt) {
        this(id, actorId, null, action, resourceType, resourceId,
                detailSummary, null, null, createdAt);
    }
}
