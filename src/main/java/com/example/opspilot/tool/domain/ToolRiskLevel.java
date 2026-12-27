package com.example.opspilot.tool.domain;

/**
 * 工具执行风险等级。
 *
 * <p>风险等级用于注册阶段的安全校验和后续审批策略选择。等级越高，工具对外部系统
 * 造成不可逆影响的可能性越大；它不等同于 Spring Security 权限，权限仍由
 * {@code PermissionCode} 负责表达。</p>
 */
public enum ToolRiskLevel {

    /** 只读且影响范围很小的查询操作。 */
    LOW,

    /** 只读但可能返回敏感或较大范围数据的查询操作。 */
    MEDIUM,

    /** 会改变外部系统状态或影响线上服务的高风险操作。 */
    HIGH,

    /** 可能造成重大、广泛或难以恢复影响的关键操作。 */
    CRITICAL
}
