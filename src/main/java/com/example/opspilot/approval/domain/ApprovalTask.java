package com.example.opspilot.approval.domain;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/**
 * 一个不可变的高风险工具审批任务快照。
 *
 * <p>任务保存申请时的工具参数和工具安全契约摘要。执行阶段只读取这里保存的参数，
 * 不接受调用方再次提交参数，从而确保审批内容与实际执行内容一致。</p>
 *
 * @param id 审批任务唯一标识
 * @param projectId 所属项目唯一标识
 * @param requesterId 申请人唯一标识
 * @param toolDefinitionId 工具定义唯一标识
 * @param toolName 工具稳定名称
 * @param requestSummary 面向审批人的请求摘要
 * @param requestArguments 已通过工具 Schema 校验的不可变参数
 * @param requestHash 工具名称和参数的 SHA-256 摘要
 * @param toolContractHash 工具安全契约的 SHA-256 摘要
 * @param idempotencyKey 调用方提供的稳定幂等键
 * @param status 当前审批状态
 * @param expiresAt 审批和执行有效期
 * @param decisionBy 做出审批决定的用户标识
 * @param decisionReason 审批或拒绝理由
 * @param decisionAt 做出决定的时间
 * @param executionLeaseUntil 当前执行领取租约截止时间
 * @param executionAttempts 已领取执行的次数
 * @param executionResult 成功执行后的结构化结果
 * @param executionFailure 最近一次执行失败的安全摘要
 * @param executedAt 成功执行时间
 * @param createdAt 创建时间
 * @param updatedAt 最近更新时间
 */
public record ApprovalTask(
        UUID id,
        UUID projectId,
        UUID requesterId,
        UUID toolDefinitionId,
        String toolName,
        String requestSummary,
        JsonNode requestArguments,
        String requestHash,
        String toolContractHash,
        String idempotencyKey,
        ApprovalStatus status,
        Instant expiresAt,
        UUID decisionBy,
        String decisionReason,
        Instant decisionAt,
        Instant executionLeaseUntil,
        int executionAttempts,
        JsonNode executionResult,
        String executionFailure,
        Instant executedAt,
        Instant createdAt,
        Instant updatedAt) {
}
