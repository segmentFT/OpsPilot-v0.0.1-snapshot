package com.example.opspilot.approval.web;

import com.example.opspilot.approval.domain.ApprovalStatus;
import com.example.opspilot.approval.domain.ApprovalTask;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/**
 * 审批任务的接口响应。
 *
 * <p>响应包含审批人核对操作所需的完整结构化参数，但不返回内部请求摘要哈希和工具契约哈希。
 * 工具 Schema 应避免接收密码、令牌等不应进入审批记录的敏感字段。</p>
 *
 * @param id 审批任务唯一标识
 * @param projectId 所属项目标识
 * @param requesterId 申请人标识
 * @param toolName 工具稳定名称
 * @param requestSummary 操作目的和影响摘要
 * @param arguments 审批和执行使用的不可变参数
 * @param idempotencyKey 调用方幂等键
 * @param status 当前状态
 * @param expiresAt 有效期截止时间
 * @param decisionBy 决策人标识
 * @param decisionReason 决策理由
 * @param decisionAt 决策时间
 * @param executionAttempts 执行领取次数
 * @param executionResult 成功执行结果
 * @param executionFailure 最近一次执行失败摘要
 * @param executedAt 成功执行时间
 * @param createdAt 创建时间
 * @param updatedAt 最近更新时间
 */
public record ApprovalTaskResponse(
        UUID id,
        UUID projectId,
        UUID requesterId,
        String toolName,
        String requestSummary,
        JsonNode arguments,
        String idempotencyKey,
        ApprovalStatus status,
        Instant expiresAt,
        UUID decisionBy,
        String decisionReason,
        Instant decisionAt,
        int executionAttempts,
        JsonNode executionResult,
        String executionFailure,
        Instant executedAt,
        Instant createdAt,
        Instant updatedAt) {

    /**
     * 将审批领域对象转换为接口响应。
     *
     * @param task 审批任务领域对象
     * @return 不暴露内部指纹的接口响应
     */
    public static ApprovalTaskResponse from(ApprovalTask task) {
        return new ApprovalTaskResponse(
                task.id(),
                task.projectId(),
                task.requesterId(),
                task.toolName(),
                task.requestSummary(),
                task.requestArguments(),
                task.idempotencyKey(),
                task.status(),
                task.expiresAt(),
                task.decisionBy(),
                task.decisionReason(),
                task.decisionAt(),
                task.executionAttempts(),
                task.executionResult(),
                task.executionFailure(),
                task.executedAt(),
                task.createdAt(),
                task.updatedAt());
    }
}
