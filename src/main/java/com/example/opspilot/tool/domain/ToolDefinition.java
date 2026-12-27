package com.example.opspilot.tool.domain;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.tool.ToolOperationType;

import java.time.Instant;
import java.util.UUID;

/**
 * Agent 工具的注册元数据。
 *
 * <p>该对象描述工具的稳定名称、给模型看的说明、输入参数 JSON Schema、权限、风险等级和
 * 超时边界。它只描述“工具是什么以及如何安全调用”，不包含具体的外部系统客户端，
 * 因此可以作为后续工具适配器和审批模块之间的稳定契约。</p>
 *
 * @param id 工具定义唯一标识
 * @param name 工具稳定名称，供 Agent 工具调用和审计日志使用
 * @param displayName 面向管理界面的中文名称
 * @param description 工具用途和调用边界说明
 * @param inputSchema 输入参数 JSON Schema 文本
 * @param operationType 工具操作类型
 * @param requiredPermission 执行或申请该工具所需的项目权限
 * @param riskLevel 工具风险等级
 * @param timeoutMillis 单次调用允许的最长时间，单位为毫秒
 * @param enabled 是否允许被 Agent 发现和调用
 * @param createdAt 创建时间
 * @param updatedAt 最近更新时间
 */
public record ToolDefinition(
        UUID id,
        String name,
        String displayName,
        String description,
        String inputSchema,
        ToolOperationType operationType,
        PermissionCode requiredPermission,
        ToolRiskLevel riskLevel,
        long timeoutMillis,
        boolean enabled,
        Instant createdAt,
        Instant updatedAt) {
}
