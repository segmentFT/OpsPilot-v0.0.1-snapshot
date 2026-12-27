package com.example.opspilot.approval.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * 创建高风险工具审批任务的请求体。
 *
 * @param toolName 工具注册中心中的稳定名称
 * @param arguments 需要审批并在执行时保持不变的工具参数
 * @param requestSummary 面向审批人的操作目的和影响摘要
 * @param idempotencyKey 调用方生成的稳定幂等键
 */
public record CreateApprovalRequest(
        @NotBlank
        @Size(max = 100)
        String toolName,

        @NotNull
        Map<String, Object> arguments,

        @NotBlank
        @Size(max = 1000)
        String requestSummary,

        @NotBlank
        @Size(min = 8, max = 100)
        @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._:-]{7,99}")
        String idempotencyKey) {
}
