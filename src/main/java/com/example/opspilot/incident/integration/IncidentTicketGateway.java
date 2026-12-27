package com.example.opspilot.incident.integration;

import com.example.opspilot.approval.domain.ApprovalTask;

import java.util.UUID;

/**
 * 获批故障工单向目标系统交付的协议边界。
 *
 * <p>审批执行器只依赖该接口，不了解 GitLab REST API 或 MCP 工具的具体协议。
 * 新适配器仍必须遵守固定项目映射和来源键幂等约束。</p>
 */
public interface IncidentTicketGateway {

    /**
     * 返回低基数的系统名称，用于持久化和指标标签。
     *
     * @return local、gitlab、mcp 等稳定名称
     */
    String provider();

    /**
     * 解析当前项目允许写入的外部项目。
     *
     * @param projectId OpsPilot 项目标识
     * @return 外部项目键
     */
    String externalProjectKey(UUID projectId);

    /**
     * 根据稳定来源键查找或创建工单。
     *
     * @param task 已通过审批且参数不可变的任务
     * @param sourceKey 写入外部描述并用于恢复查询的稳定来源键
     * @return 已创建或已存在的工单引用
     */
    IncidentTicketReference createOrFind(ApprovalTask task, String sourceKey);
}
