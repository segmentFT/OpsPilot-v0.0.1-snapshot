package com.example.opspilot.approval.domain;

/**
 * 高风险操作审批任务状态。
 *
 * <p>状态转换由审批应用服务和执行服务集中控制，接口调用方不能直接指定状态。</p>
 */
public enum ApprovalStatus {
    /** 等待具备审批权限的用户做出决定。 */
    PENDING,
    /** 已批准，允许执行服务领取任务。 */
    APPROVED,
    /** 已拒绝，不能再执行。 */
    REJECTED,
    /** 超过有效期，不能再审批或执行。 */
    EXPIRED,
    /** 已被一个执行节点领取，处于执行租约内。 */
    EXECUTING,
    /** 工具副作用已经成功完成。 */
    EXECUTED,
    /** 工具执行失败，可以在有效期内使用相同幂等键重试。 */
    EXECUTION_FAILED
}
