package com.example.opspilot.audit.repository;

import com.example.opspilot.audit.domain.AuditEvent;

import java.util.List;
import java.util.UUID;

/**
 * 审计事件持久化接口。
 *
 * <p>审计事件只允许追加，不提供修改和删除方法，确保关键操作能够按时间顺序追溯。</p>
 */
public interface AuditRepository {

    /**
     * 追加一条审计事件。
     *
     * @param event 待保存的审计事件
     */
    void append(AuditEvent event);

    /**
     * 查询最近的审计事件。
     *
     * @param limit 最大返回数量
     * @return 按发生时间倒序排列的审计事件
     */
    List<AuditEvent> findRecent(int limit);

    /**
     * 按项目、操作者和资源类型筛选审计事件。
     *
     * @param projectId 可选项目标识
     * @param actorId 可选操作者标识
     * @param resourceType 可选资源类型
     * @param limit 最大返回数量
     * @return 按发生时间倒序排列的审计事件
     */
    default List<AuditEvent> findRecent(
            UUID projectId,
            UUID actorId,
            String resourceType,
            int limit) {
        return findRecent(projectId, actorId, resourceType, null, limit);
    }

    /**
     * 按项目、操作者、资源类型和 traceId 筛选审计事件。
     *
     * @param projectId 可选项目标识
     * @param actorId 可选操作者标识
     * @param resourceType 可选资源类型
     * @param traceId 可选 OpenTelemetry 链路标识
     * @param limit 最大返回数量
     * @return 按发生时间倒序排列的审计事件
     */
    default List<AuditEvent> findRecent(
            UUID projectId,
            UUID actorId,
            String resourceType,
            String traceId,
            int limit) {
        return findRecent(limit);
    }
}
