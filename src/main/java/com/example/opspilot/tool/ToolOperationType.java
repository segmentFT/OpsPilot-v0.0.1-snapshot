package com.example.opspilot.tool;

/**
 * Agent 工具按照是否改变外部系统状态划分的操作类型。
 *
 * <p>只读工具可以在授权后立即执行；写操作只能创建待审批请求，不能由 Agent 直接执行。</p>
 */
public enum ToolOperationType {
    /** 查询日志、指标、历史工单等不会改变外部状态的操作。 */
    READ_ONLY,
    /** 重启、回滚、发送通知等会改变外部状态且需要审批的操作。 */
    WRITE_REQUIRES_APPROVAL
}
