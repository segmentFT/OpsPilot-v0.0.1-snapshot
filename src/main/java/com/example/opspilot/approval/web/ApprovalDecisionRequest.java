package com.example.opspilot.approval.web;

import jakarta.validation.constraints.Size;

/**
 * 审批人提交的批准或拒绝说明。
 *
 * <p>批准时理由可以为空，拒绝时应用服务要求填写理由。</p>
 *
 * @param reason 审批决定理由
 */
public record ApprovalDecisionRequest(
        @Size(max = 500)
        String reason) {
}
