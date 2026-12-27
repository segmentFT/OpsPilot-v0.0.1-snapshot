package com.example.opspilot.agent.service;

import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.approval.service.ApprovalExecutionService;
import com.example.opspilot.approval.service.ApprovalTaskService;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.example.opspilot.tool.ToolAuthorizationService;
import com.example.opspilot.tool.ToolOperationType;
import com.example.opspilot.tool.domain.ToolDefinition;
import com.example.opspilot.tool.service.ToolCallLogService;
import com.example.opspilot.tool.service.ToolRegistryService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.Observation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * 执行一条模型工具调用请求。
 *
 * <p>所有调用都先经过注册中心的启用状态和 JSON Schema 校验，再经过项目权限校验。
 * 只读工具交给只读执行器；没有对应批准任务的写工具调用会创建审批任务，已经批准且参数
 * 完全匹配的写工具调用则复用原审批任务并进入幂等执行服务。</p>
 */
@Service
public class AgentToolExecutionService {

    private final ToolRegistryService toolRegistryService;
    private final ToolAuthorizationService toolAuthorizationService;
    private final ToolCallLogService toolCallLogService;
    private final ApprovalTaskService approvalTaskService;
    private final ApprovalExecutionService approvalExecutionService;
    private final AgentToolExecutorRegistry executorRegistry;
    private final ObjectMapper objectMapper;
    private final OpsPilotTelemetry telemetry;

    /**
     * 创建 Agent 工具调用协调器。
     *
     * <p>协调器同时持有审批申请服务和获批执行服务：前者负责首次写工具调用的审批任务创建，
     * 后者负责审批通过后的状态复核、分布式锁、执行租约和下游幂等写入。两条路径共享同一个
     * 工具注册中心和权限守卫，避免 Agent 调用绕过普通工具调用边界。</p>
     *
     * @param toolRegistryService 工具定义与参数 Schema 校验服务
     * @param toolAuthorizationService 项目级工具权限守卫
     * @param toolCallLogService 工具调用审计日志服务
     * @param approvalTaskService 审批任务创建和 Agent 任务匹配服务
     * @param approvalExecutionService 获批写工具幂等执行服务
     * @param executorRegistry 只读 Agent 工具执行器注册表
     * @param objectMapper 工具参数和结果 JSON 映射器
     * @param telemetry 工具调用指标和 OpenTelemetry 业务跨度组件
     */
    @Autowired
    public AgentToolExecutionService(
            ToolRegistryService toolRegistryService,
            ToolAuthorizationService toolAuthorizationService,
            ToolCallLogService toolCallLogService,
            ApprovalTaskService approvalTaskService,
            ApprovalExecutionService approvalExecutionService,
            AgentToolExecutorRegistry executorRegistry,
            ObjectMapper objectMapper,
            OpsPilotTelemetry telemetry) {
        this.toolRegistryService = toolRegistryService;
        this.toolAuthorizationService = toolAuthorizationService;
        this.toolCallLogService = toolCallLogService;
        this.approvalTaskService = approvalTaskService;
        this.approvalExecutionService = approvalExecutionService;
        this.executorRegistry = executorRegistry;
        this.objectMapper = objectMapper;
        this.telemetry = telemetry;
    }

    /**
     * 创建使用内存指标注册表的工具调用协调器。
     *
     * <p>该重载保留给已有单元测试；生产环境使用包含 {@link OpsPilotTelemetry} 的构造方法。</p>
     *
     * @param toolRegistryService 工具注册中心
     * @param toolAuthorizationService 工具权限守卫
     * @param toolCallLogService 工具调用日志服务
     * @param approvalTaskService 审批任务服务
     * @param approvalExecutionService 审批执行服务
     * @param executorRegistry 只读工具执行器注册表
     * @param objectMapper JSON 映射器
     */
    public AgentToolExecutionService(
            ToolRegistryService toolRegistryService,
            ToolAuthorizationService toolAuthorizationService,
            ToolCallLogService toolCallLogService,
            ApprovalTaskService approvalTaskService,
            ApprovalExecutionService approvalExecutionService,
            AgentToolExecutorRegistry executorRegistry,
            ObjectMapper objectMapper) {
        this(
                toolRegistryService,
                toolAuthorizationService,
                toolCallLogService,
                approvalTaskService,
                approvalExecutionService,
                executorRegistry,
                objectMapper,
                OpsPilotTelemetry.noOp());
    }

    /**
     * 执行模型请求的一条工具调用，并生成可以直接放入 tool 消息的 JSON 结果。
     *
     * @param authentication 当前用户身份
     * @param projectId 当前项目
     * @param conversationId 当前会话，可为空
     * @param call 模型工具调用
     * @return 工具调用结果
     */
    public AgentToolResult execute(
            Authentication authentication,
            UUID projectId,
            UUID conversationId,
            com.example.opspilot.agent.domain.AgentToolCall call) {
        long startedNanos = System.nanoTime();
        ToolDefinition metricDefinition = findDefinitionForMetrics(call);
        String metricToolName = metricDefinition == null ? "unknown" : metricDefinition.name();
        String operationType = metricDefinition == null
                ? "unknown"
                : metricDefinition.operationType().name();
        Observation observation = telemetry.startObservation(
                "opspilot.tool.execution",
                "tool " + metricToolName,
                Map.of(
                        "tool", metricToolName,
                        "operation", operationType),
                Map.of(
                        "project.id", projectId == null ? "" : projectId.toString(),
                        "conversation.id", conversationId == null ? "" : conversationId.toString(),
                        "tool.call.id", call == null || call.id() == null ? "" : call.id()));
        String outcome = ErrorCode.INTERNAL_ERROR.code();
        Throwable failure = null;
        try (Observation.Scope ignored = observation.openScope()) {
            AgentToolResult result = executeObserved(authentication, projectId, conversationId, call);
            outcome = result.success()
                    ? "success"
                    : result.content().path("errorCode").asText("failed");
            return result;
        } catch (RuntimeException exception) {
            failure = exception;
            outcome = exception instanceof BusinessException businessException
                    ? businessException.getErrorCode().code()
                    : ErrorCode.INTERNAL_ERROR.code();
            throw exception;
        } finally {
            telemetry.recordToolCall(
                    metricToolName,
                    operationType,
                    outcome,
                    System.nanoTime() - startedNanos);
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 执行工具调用的原始协调逻辑。
     *
     * <p>公共入口在本方法外建立统一指标和链路跨度；本方法继续负责参数校验、权限检查、
     * 工具审计日志、审批分流以及安全错误结果转换。</p>
     */
    private AgentToolResult executeObserved(
            Authentication authentication,
            UUID projectId,
            UUID conversationId,
            com.example.opspilot.agent.domain.AgentToolCall call) {
        if (call == null) {
            return AgentToolResult.failure(null, "unknown", "TOOL_INVOCATION_INVALID", "工具调用为空");
        }
        UUID logId = null;
        Instant startedAt = Instant.now();
        ToolDefinition definition = null;
        Map<String, Object> arguments = Map.of();
        try {
            arguments = call.argumentsAsMap(objectMapper);
            definition = toolRegistryService.validateInvocation(call.name(), arguments);
            toolAuthorizationService.requirePermission(authentication, projectId, definition);
            logId = toolCallLogService.start(conversationId, definition.name(), arguments);

            JsonNode result;
            if (definition.operationType() == ToolOperationType.WRITE_REQUIRES_APPROVAL) {
                /*
                 * 写工具的首次调用仍然只创建审批任务；审批通过后，使用同一组参数再次调用
                 * 时才会命中下面的已批准任务并执行真实副作用。参数指纹由审批服务计算，
                 * 因此模型不能借助“工具名相同”替换已经审核过的目标或操作内容。
                 */
                ApprovalTask approvedTask = approvalTaskService.findAgentExecutableTask(
                                authentication,
                                projectId,
                                definition.name(),
                                arguments)
                        .orElse(null);
                result = approvedTask == null
                        ? createApproval(authentication, projectId, call, arguments)
                        : executeApproved(authentication, projectId, conversationId, approvedTask);
            } else {
                AgentToolExecutor executor = executorRegistry.find(definition.name());
                if (executor == null) {
                    throw new BusinessException(
                            ErrorCode.APPROVAL_EXECUTOR_NOT_FOUND,
                            "工具 " + definition.name() + " 当前没有可用执行器");
                }
                result = executor.execute(
                        new AgentToolExecutionContext(authentication, projectId, conversationId, call.id()),
                        arguments);
                if (result == null) {
                    throw new BusinessException(ErrorCode.AGENT_RESPONSE_INVALID, "工具返回结果为空");
                }
            }
            toolCallLogService.success(logId, startedAt);
            return AgentToolResult.success(call.id(), definition.name(), result);
        } catch (OperationalToolException exception) {
            finishFailure(
                    logId,
                    startedAt,
                    exception.logStatus(),
                    exception.errorCode() + ": " + exception.safeMessage());
            return AgentToolResult.failure(
                    call.id(),
                    definition == null ? call.name() : definition.name(),
                    exception.errorCode(),
                    exception.safeMessage());
        } catch (BusinessException exception) {
            if (logId == null && definition != null) {
                try {
                    toolCallLogService.denied(
                            conversationId,
                            definition.name(),
                            arguments,
                            exception.getMessage());
                } catch (RuntimeException ignored) {
                    // 日志依赖失败不能覆盖工具调用的安全错误结果。
                }
            } else {
                /*
                 * tool_call_log.status 只有 FAILED、TIMEOUT、DENIED 等有限状态；业务错误码写入
                 * 安全错误摘要和 Agent 结果，不能把任意错误码直接写入状态列破坏数据库约束。
                 */
                finishFailure(
                        logId,
                        startedAt,
                        "FAILED",
                        exception.getErrorCode().code() + ": " + exception.getMessage());
            }
            return AgentToolResult.failure(
                    call.id(),
                    definition == null ? call.name() : definition.name(),
                    exception.getErrorCode().code(),
                    exception.getMessage());
        } catch (Exception exception) {
            finishFailure(logId, startedAt, "TOOL_EXECUTION_FAILED", "工具执行失败");
            return AgentToolResult.failure(
                    call.id(),
                    definition == null ? call.name() : definition.name(),
                    "TOOL_EXECUTION_FAILED",
                    "工具执行失败");
        }
    }

    /**
     * 在正式参数校验前解析受控的工具名称和操作类型，仅用于指标标签。
     *
     * <p>模型返回未知工具名时统一使用 {@code unknown}，避免攻击者构造大量名称导致
     * Prometheus 产生高基数时序。正式调用仍由后续 {@code validateInvocation} 完整校验。</p>
     *
     * @param call 模型工具调用，可以为空
     * @return 已注册工具定义；未知或不可用时返回空
     */
    private ToolDefinition findDefinitionForMetrics(
            com.example.opspilot.agent.domain.AgentToolCall call) {
        if (call == null || call.name() == null || call.name().isBlank()) {
            return null;
        }
        try {
            return toolRegistryService.get(call.name());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * 执行与本次 Agent 调用参数完全匹配的已批准任务。
     *
     * <p>实际参数仍然只从审批任务读取，Agent 传入的参数只用于在进入本方法前计算匹配指纹。
     * 执行服务会再次检查任务状态、工具契约、权限、过期时间和幂等锁；这里仅把执行结果包装
     * 成模型可以理解的结构化工具结果。</p>
     *
     * @param authentication 当前用户身份
     * @param projectId 当前项目
     * @param conversationId 当前会话，可以为空
     * @param approvedTask 已匹配的审批任务
     * @return 可回传给模型的写工具执行结果
     */
    private JsonNode executeApproved(
            Authentication authentication,
            UUID projectId,
            UUID conversationId,
            ApprovalTask approvedTask) {
        ApprovalTask executedTask = approvalExecutionService.execute(
                authentication,
                projectId,
                approvedTask.id(),
                conversationId);
        if (executedTask.executionResult() == null) {
            throw new BusinessException(
                    ErrorCode.APPROVAL_EXECUTION_FAILED,
                    "审批任务已进入执行流程，但没有返回结构化执行结果");
        }
        return objectMapper.createObjectNode()
                .put("status", executedTask.status().name())
                .put("approvalTaskId", executedTask.id().toString())
                .set("executionResult", executedTask.executionResult());
    }

    private JsonNode createApproval(
            Authentication authentication,
            UUID projectId,
            com.example.opspilot.agent.domain.AgentToolCall call,
            Map<String, Object> arguments) {
        String requestSummary = "Agent 请求调用工具 " + call.name();
        ApprovalTask task = approvalTaskService.create(
                authentication,
                projectId,
                call.name(),
                arguments,
                requestSummary,
                idempotencyKey(call.id()));
        return objectMapper.createObjectNode()
                .put("status", "APPROVAL_REQUIRED")
                .put("approvalTaskId", task.id().toString())
                .put("toolName", task.toolName())
                .put("approvalStatus", task.status().name())
                .put("message", "工具需要人工审批，审批通过后才能执行");
    }

    private String idempotencyKey(String callId) {
        String value = callId == null ? UUID.randomUUID().toString() : callId;
        String normalized = value.replaceAll("[^A-Za-z0-9._:-]", "-");
        if (normalized.length() < 8) {
            normalized = normalized + "-" + UUID.randomUUID().toString().substring(0, 8);
        }
        return "agent-" + normalized.substring(0, Math.min(normalized.length(), 88));
    }

    private void finishFailure(UUID logId, Instant startedAt, String status, String message) {
        if (logId == null) {
            return;
        }
        try {
            toolCallLogService.failure(logId, status, startedAt, message);
        } catch (RuntimeException ignored) {
            // 工具日志失败不能覆盖原始工具调用结果。
        }
    }

    /**
     * 一条可回传给模型的工具结果。
     */
    public record AgentToolResult(
            String callId,
            String toolName,
            JsonNode content,
            boolean success) {

        static AgentToolResult success(String callId, String toolName, JsonNode content) {
            return new AgentToolResult(callId, toolName, content, true);
        }

        static AgentToolResult failure(String callId, String toolName, String code, String message) {
            ObjectMapper mapper = new ObjectMapper();
            return new AgentToolResult(
                    callId,
                    toolName,
                    mapper.createObjectNode()
                            .put("ok", false)
                            .put("errorCode", code)
                            .put("message", message == null ? "工具调用失败" : message),
                    false);
        }
    }
}
