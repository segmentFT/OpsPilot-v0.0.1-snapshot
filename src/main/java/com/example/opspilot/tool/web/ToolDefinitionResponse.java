package com.example.opspilot.tool.web;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.tool.ToolOperationType;
import com.example.opspilot.tool.domain.ToolDefinition;
import com.example.opspilot.tool.domain.ToolRiskLevel;

import java.time.Instant;
import java.util.UUID;

/**
 * 面向管理员接口的工具定义响应。
 *
 * <p>工具定义没有服务器文件路径、密钥或外部客户端对象，因此可以完整返回给工具管理界面。
 * 实际调用参数和工具返回值不属于该响应，会单独进入调用日志边界。</p>
 *
 * @param id 工具定义唯一标识
 * @param name 工具稳定名称
 * @param displayName 工具中文名称
 * @param description 工具用途描述
 * @param inputSchema 输入参数 JSON Schema
 * @param operationType 工具操作类型
 * @param requiredPermission 工具所需项目权限
 * @param riskLevel 工具风险等级
 * @param timeoutMillis 工具调用超时时间
 * @param enabled 是否启用
 * @param createdAt 创建时间
 * @param updatedAt 更新时间
 */
public record ToolDefinitionResponse(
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

    /**
     * 将工具定义领域对象转换为 API 响应。
     *
     * @param definition 工具定义
     * @return 管理员接口响应
     */
    public static ToolDefinitionResponse from(ToolDefinition definition) {
        return new ToolDefinitionResponse(
                definition.id(),
                definition.name(),
                definition.displayName(),
                definition.description(),
                definition.inputSchema(),
                definition.operationType(),
                definition.requiredPermission(),
                definition.riskLevel(),
                definition.timeoutMillis(),
                definition.enabled(),
                definition.createdAt(),
                definition.updatedAt());
    }
}
