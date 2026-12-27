package com.example.opspilot.incident.repository;

import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.incident.domain.IncidentTicket;
import com.example.opspilot.incident.integration.IncidentTicketReference;

import java.time.Instant;
import java.util.Optional;

/**
 * 故障工单本地投影仓储。
 *
 * <p>仓储先按审批任务唯一键预留记录，再在外部调用成功后保存外部引用。外部响应丢失时，
 * 预留记录仍然存在，下一次执行可以使用同一来源键向外部系统恢复查询。</p>
 */
public interface IncidentTicketRepository {

    /**
     * 创建或读取来源审批任务对应的本地工单记录。
     *
     * @param task 已批准的不可变审批任务
     * @param deliveryMode LOCAL 或 GITLAB
     * @param externalSystem 外部系统稳定名称
     * @param externalProjectKey 外部项目标识
     * @param externalSourceKey 跨系统稳定来源键
     * @param now 当前时间
     * @return 已存在或新建的唯一工单记录
     */
    IncidentTicket reserve(
            ApprovalTask task,
            String deliveryMode,
            String externalSystem,
            String externalProjectKey,
            String externalSourceKey,
            Instant now);

    /**
     * 把工单标记为已交付并保存外部稳定引用。
     *
     * @param sourceApprovalTaskId 来源审批任务标识
     * @param reference 外部工单引用
     * @param now 确认交付时间
     * @return 更新后的本地投影
     */
    IncidentTicket markDelivered(
            java.util.UUID sourceApprovalTaskId,
            IncidentTicketReference reference,
            Instant now);

    /**
     * 保存最近一次外部交付失败的安全摘要。
     *
     * @param sourceApprovalTaskId 来源审批任务标识
     * @param safeFailure 不含令牌、响应正文或内部堆栈的摘要
     * @param now 更新时间
     */
    void markFailed(java.util.UUID sourceApprovalTaskId, String safeFailure, Instant now);

    /**
     * 按审批任务读取本地工单投影。
     *
     * @param sourceApprovalTaskId 来源审批任务标识
     * @return 存在时返回工单
     */
    Optional<IncidentTicket> findByApprovalTaskId(java.util.UUID sourceApprovalTaskId);
}
