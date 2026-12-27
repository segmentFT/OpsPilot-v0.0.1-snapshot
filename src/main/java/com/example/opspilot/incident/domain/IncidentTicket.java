package com.example.opspilot.incident.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 故障工单本地投影。
 *
 * <p>无论当前部署使用本地模式还是 GitLab 模式，系统都会为每个审批任务保留一条本地记录。
 * 该记录既是审计索引，也是外部请求失败后恢复执行的状态锚点。</p>
 *
 * @param id 本地工单标识
 * @param projectId 所属 OpsPilot 项目
 * @param sourceApprovalTaskId 来源审批任务
 * @param title 工单标题
 * @param summary 工单摘要
 * @param serviceName 责任服务
 * @param status 业务状态，例如 OPEN
 * @param createdBy 申请人
 * @param deliveryMode 交付模式，例如 LOCAL 或 GITLAB
 * @param deliveryStatus 外部交付状态
 * @param externalSystem 外部系统名称
 * @param externalProjectKey 外部项目标识
 * @param externalTicketId 外部系统全局工单标识
 * @param externalTicketKey 适合展示的外部工单编号
 * @param externalTicketUrl 外部工单页面地址
 * @param externalSourceKey 写入外部工单的稳定来源标记
 * @param deliveryFailure 最近一次失败的安全摘要
 * @param deliveredAt 确认交付时间
 * @param createdAt 本地记录创建时间
 * @param updatedAt 最近更新时间
 */
public record IncidentTicket(
        UUID id,
        UUID projectId,
        UUID sourceApprovalTaskId,
        String title,
        String summary,
        String serviceName,
        String status,
        UUID createdBy,
        String deliveryMode,
        IncidentDeliveryStatus deliveryStatus,
        String externalSystem,
        String externalProjectKey,
        String externalTicketId,
        String externalTicketKey,
        String externalTicketUrl,
        String externalSourceKey,
        String deliveryFailure,
        Instant deliveredAt,
        Instant createdAt,
        Instant updatedAt) {
}
