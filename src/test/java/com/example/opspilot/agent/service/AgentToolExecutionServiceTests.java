package com.example.opspilot.agent.service;

import com.example.opspilot.approval.domain.ApprovalStatus;
import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.approval.service.ApprovalExecutionService;
import com.example.opspilot.approval.service.ApprovalTaskService;
import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.tool.ToolAuthorizationService;
import com.example.opspilot.tool.ToolOperationType;
import com.example.opspilot.tool.domain.ToolDefinition;
import com.example.opspilot.tool.domain.ToolRiskLevel;
import com.example.opspilot.tool.service.ToolCallLogService;
import com.example.opspilot.tool.service.ToolRegistryService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Agent 写工具调用边界测试。
 *
 * <p>这些测试覆盖审批通过后的新路径：Agent 仍然通过工具名和参数发起调用，但服务会把
 * 参数转换为审批指纹，命中原任务后交给获批执行服务，而不是重新创建审批任务或直接绕过
 * 幂等、租约和指纹校验。</p>
 */
class AgentToolExecutionServiceTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 验证审批通过后，Agent 调用相同参数会执行原审批任务并返回结构化结果。
     */
    @Test
    void executesMatchingApprovedWriteTask() throws Exception {
        ToolRegistryService registry = mock(ToolRegistryService.class);
        ToolAuthorizationService authorization = mock(ToolAuthorizationService.class);
        ToolCallLogService callLogs = mock(ToolCallLogService.class);
        ApprovalTaskService approvals = mock(ApprovalTaskService.class);
        ApprovalExecutionService execution = mock(ApprovalExecutionService.class);
        AgentToolExecutorRegistry readOnlyExecutors = mock(AgentToolExecutorRegistry.class);
        Authentication authentication = mock(Authentication.class);
        UUID projectId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ToolDefinition definition = writeDefinition();
        ApprovalTask approvedTask = task(taskId, ApprovalStatus.APPROVED, null);
        JsonNode executionResult = objectMapper.createObjectNode()
                .put("incidentId", "incident-1")
                .put("status", "OPEN");
        ApprovalTask executedTask = task(taskId, ApprovalStatus.EXECUTED, executionResult);

        when(registry.validateInvocation(eq("incident.create"), any())).thenReturn(definition);
        when(callLogs.start(eq(conversationId), eq("incident.create"), any()))
                .thenReturn(UUID.randomUUID());
        when(approvals.findAgentExecutableTask(
                eq(authentication), eq(projectId), eq("incident.create"), any()))
                .thenReturn(Optional.of(approvedTask));
        when(execution.execute(authentication, projectId, taskId, conversationId))
                .thenReturn(executedTask);

        AgentToolExecutionService service = new AgentToolExecutionService(
                registry,
                authorization,
                callLogs,
                approvals,
                execution,
                readOnlyExecutors,
                objectMapper);

        AgentToolExecutionService.AgentToolResult result = service.execute(
                authentication,
                projectId,
                conversationId,
                new com.example.opspilot.agent.domain.AgentToolCall(
                        "call-1",
                        "incident.create",
                        objectMapper.readTree("""
                                {"title":"支付服务异常","summary":"错误率升高","service":"payment-service"}
                                """)));

        assertThat(result.success()).isTrue();
        assertThat(result.content().path("status").asText()).isEqualTo("EXECUTED");
        assertThat(result.content().path("executionResult").path("incidentId").asText())
                .isEqualTo("incident-1");
        verify(execution).execute(authentication, projectId, taskId, conversationId);
        verify(approvals, never()).create(any(), any(), any(), any(), any(), any());
    }

    /**
     * 验证没有匹配审批任务时，写工具仍然只创建审批任务，不会调用获批执行器。
     */
    @Test
    void createsApprovalWhenWriteCallHasNoMatchingApprovedTask() throws Exception {
        ToolRegistryService registry = mock(ToolRegistryService.class);
        ToolAuthorizationService authorization = mock(ToolAuthorizationService.class);
        ToolCallLogService callLogs = mock(ToolCallLogService.class);
        ApprovalTaskService approvals = mock(ApprovalTaskService.class);
        ApprovalExecutionService execution = mock(ApprovalExecutionService.class);
        AgentToolExecutorRegistry readOnlyExecutors = mock(AgentToolExecutorRegistry.class);
        Authentication authentication = mock(Authentication.class);
        UUID projectId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        ToolDefinition definition = writeDefinition();
        ApprovalTask pendingTask = task(UUID.randomUUID(), ApprovalStatus.PENDING, null);

        when(registry.validateInvocation(eq("incident.create"), any())).thenReturn(definition);
        when(callLogs.start(eq(conversationId), eq("incident.create"), any()))
                .thenReturn(UUID.randomUUID());
        when(approvals.findAgentExecutableTask(
                eq(authentication), eq(projectId), eq("incident.create"), any()))
                .thenReturn(Optional.empty());
        when(approvals.create(
                eq(authentication), eq(projectId), eq("incident.create"), any(), any(), any()))
                .thenReturn(pendingTask);

        AgentToolExecutionService service = new AgentToolExecutionService(
                registry,
                authorization,
                callLogs,
                approvals,
                execution,
                readOnlyExecutors,
                objectMapper);

        AgentToolExecutionService.AgentToolResult result = service.execute(
                authentication,
                projectId,
                conversationId,
                new com.example.opspilot.agent.domain.AgentToolCall(
                        "call-2",
                        "incident.create",
                        objectMapper.readTree("""
                                {"title":"支付服务异常","summary":"错误率升高","service":"payment-service"}
                                """)));

        assertThat(result.success()).isTrue();
        assertThat(result.content().path("status").asText()).isEqualTo("APPROVAL_REQUIRED");
        verify(execution, never()).execute(any(), any(), any(), any());
    }

    /**
     * 验证外部数据源超时会返回稳定错误码，并把工具审计状态收敛为数据库允许的 TIMEOUT。
     */
    @Test
    void recordsOperationalSourceTimeoutWithValidAuditStatus() throws Exception {
        ToolRegistryService registry = mock(ToolRegistryService.class);
        ToolAuthorizationService authorization = mock(ToolAuthorizationService.class);
        ToolCallLogService callLogs = mock(ToolCallLogService.class);
        ApprovalTaskService approvals = mock(ApprovalTaskService.class);
        ApprovalExecutionService execution = mock(ApprovalExecutionService.class);
        AgentToolExecutorRegistry readOnlyExecutors = mock(AgentToolExecutorRegistry.class);
        AgentToolExecutor executor = mock(AgentToolExecutor.class);
        Authentication authentication = mock(Authentication.class);
        UUID projectId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        UUID logId = UUID.randomUUID();
        ToolDefinition definition = readDefinition();

        when(registry.validateInvocation(eq("log.search"), any())).thenReturn(definition);
        when(callLogs.start(eq(conversationId), eq("log.search"), any())).thenReturn(logId);
        when(readOnlyExecutors.find("log.search")).thenReturn(executor);
        when(executor.execute(any(), any())).thenThrow(OperationalToolException.sourceTimeout());

        AgentToolExecutionService service = new AgentToolExecutionService(
                registry,
                authorization,
                callLogs,
                approvals,
                execution,
                readOnlyExecutors,
                objectMapper);

        AgentToolExecutionService.AgentToolResult result = service.execute(
                authentication,
                projectId,
                conversationId,
                new com.example.opspilot.agent.domain.AgentToolCall(
                        "call-timeout",
                        "log.search",
                        objectMapper.readTree("""
                                {"service":"payment-api","keyword":"502","minutes":30}
                                """)));

        assertThat(result.success()).isFalse();
        assertThat(result.content().path("errorCode").asText())
                .isEqualTo("OPERATIONAL_SOURCE_TIMEOUT");
        verify(callLogs).failure(
                eq(logId),
                eq("TIMEOUT"),
                any(Instant.class),
                contains("OPERATIONAL_SOURCE_TIMEOUT"));
    }

    /**
     * 构造测试用高风险写工具定义。
     *
     * @return 与默认 incident.create 工具契约一致的定义
     */
    private ToolDefinition writeDefinition() {
        return new ToolDefinition(
                UUID.randomUUID(),
                "incident.create",
                "创建故障工单",
                "创建一张故障工单",
                "{\"type\":\"object\"}",
                ToolOperationType.WRITE_REQUIRES_APPROVAL,
                PermissionCode.TOOL_WRITE_REQUEST,
                ToolRiskLevel.HIGH,
                5000,
                true,
                Instant.now(),
                Instant.now());
    }

    /**
     * 构造测试用只读日志工具定义。
     *
     * @return 与默认 log.search 契约语义一致的工具定义
     */
    private ToolDefinition readDefinition() {
        Instant now = Instant.now();
        return new ToolDefinition(
                UUID.randomUUID(),
                "log.search",
                "查询错误日志",
                "查询指定服务日志",
                "{\"type\":\"object\"}",
                ToolOperationType.READ_ONLY,
                PermissionCode.TOOL_READ_EXECUTE,
                ToolRiskLevel.LOW,
                5000,
                true,
                now,
                now);
    }

    /**
     * 构造审批任务快照，测试只关注状态和执行结果，其余字段使用合法占位值。
     *
     * @param id 任务标识
     * @param status 任务状态
     * @param executionResult 执行结果
     * @return 审批任务快照
     */
    private ApprovalTask task(UUID id, ApprovalStatus status, JsonNode executionResult) {
        Instant now = Instant.now();
        return new ApprovalTask(
                id,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "incident.create",
                "Agent 创建故障工单",
                objectMapper.createObjectNode()
                        .put("title", "支付服务异常")
                        .put("summary", "错误率升高")
                        .put("service", "payment-service"),
                "request-hash",
                "contract-hash",
                "agent-call-12345678",
                status,
                now.plusSeconds(1800),
                UUID.randomUUID(),
                "同意",
                now,
                null,
                0,
                executionResult,
                null,
                status == ApprovalStatus.EXECUTED ? now : null,
                now,
                now);
    }
}
