package com.example.opspilot.tool.web;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.tool.ToolOperationType;
import com.example.opspilot.tool.domain.ToolRiskLevel;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 管理员注册或更新工具定义时提交的请求体。
 *
 * <p>工具名称由路径参数提供，避免同一次请求出现两个可能不一致的名称。输入参数 Schema
 * 仍会由注册中心进行结构校验，字段约束只负责尽早拒绝明显无效的请求。</p>
 *
 * @param displayName 工具中文名称
 * @param description 工具用途和调用边界
 * @param inputSchema 工具输入参数 JSON Schema
 * @param operationType 工具操作类型
 * @param requiredPermission 工具所需项目权限
 * @param riskLevel 工具风险等级
 * @param timeoutMillis 工具调用超时时间，单位为毫秒
 * @param enabled 是否启用工具；省略时由参数校验拒绝，而不是静默注册为停用
 */
public record ToolDefinitionRequest(
        @NotBlank(message = "工具中文名称不能为空")
        @Size(max = 150, message = "工具中文名称不能超过 150 个字符")
        String displayName,
        @NotBlank(message = "工具描述不能为空")
        @Size(max = 1000, message = "工具描述不能超过 1000 个字符")
        String description,
        @NotBlank(message = "工具参数 Schema 不能为空")
        @Size(max = 20000, message = "工具参数 Schema 不能超过 20000 个字符")
        String inputSchema,
        @NotNull(message = "工具操作类型不能为空")
        ToolOperationType operationType,
        @NotNull(message = "工具权限不能为空")
        PermissionCode requiredPermission,
        @NotNull(message = "工具风险等级不能为空")
        ToolRiskLevel riskLevel,
        @NotNull(message = "工具超时时间不能为空")
        @Min(value = 100, message = "工具超时时间不能小于 100 毫秒")
        @Max(value = 120000, message = "工具超时时间不能超过 120000 毫秒")
        Long timeoutMillis,
        @NotNull(message = "工具启用状态不能为空")
        Boolean enabled) {
}
