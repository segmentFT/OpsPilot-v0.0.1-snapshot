package com.example.opspilot.approval.service;

import com.example.opspilot.approval.config.ApprovalProperties;
import com.example.opspilot.approval.domain.ApprovalStatus;
import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.approval.execution.ApprovedToolExecutor;
import com.example.opspilot.approval.execution.ApprovedToolExecutorRegistry;
import com.example.opspilot.approval.lock.ApprovalExecutionLock;
import com.example.opspilot.approval.repository.ApprovalTaskRepository;
import com.example.opspilot.audit.service.AuditService;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.example.opspilot.tool.ToolAuthorizationService;
import com.example.opspilot.tool.ToolOperationType;
import com.example.opspilot.tool.domain.ToolDefinition;
import com.example.opspilot.tool.service.ToolRegistryService;
import com.example.opspilot.tool.service.ToolCallLogService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.Observation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * 获批写工具的幂等执行协调服务。
 *
 * <p>执行采用三层保护：Redis 锁阻止跨节点同时争抢，数据库条件更新保证只有一个节点领取租约，
 * 具体执行器再使用审批任务标识作为下游幂等键。重复调用已成功任务时直接返回原结果。</p>
 */
@Service
public class ApprovalExecutionService {

    private static final int MAX_FAILURE_LENGTH = 1000;
    private static final Logger log = LoggerFactory.getLogger(ApprovalExecutionService.class);

    private final ApprovalTaskRepository repository;
    private final ApprovalTaskService approvalTaskService;
    private final ToolRegistryService toolRegistryService;
    private final ToolAuthorizationService toolAuthorizationService;
    private final ApprovalFingerprintService fingerprintService;
    private final ApprovedToolExecutorRegistry executorRegistry;
    private final ApprovalExecutionLock executionLock;
    private final ApprovalProperties properties;
    private final ObjectMapper objectMapper;
    private final ToolCallLogService toolCallLogService;
    private final AuditService auditService;
    private final OpsPilotTelemetry telemetry;
    private final Clock clock;

    /**
     * 创建审批执行服务，生产运行时使用系统 UTC 时钟。
     *
     * @param repository 审批任务仓储
     * @param approvalTaskService 审批任务服务
     * @param toolRegistryService 工具注册中心
     * @param toolAuthorizationService 工具权限守卫
     * @param fingerprintService 审批指纹服务
     * @param executorRegistry 获批工具执行器注册表
     * @param executionLock 审批执行锁
     * @param properties 审批配置
     * @param objectMapper JSON 映射器
     * @param auditService 审批执行审计服务
     * @param telemetry 审批执行指标和 OpenTelemetry 业务跨度组件
     */
    @Autowired
    public ApprovalExecutionService(
            ApprovalTaskRepository repository,
            ApprovalTaskService approvalTaskService,
            ToolRegistryService toolRegistryService,
            ToolAuthorizationService toolAuthorizationService,
            ApprovalFingerprintService fingerprintService,
            ApprovedToolExecutorRegistry executorRegistry,
            ApprovalExecutionLock executionLock,
            ApprovalProperties properties,
            ObjectMapper objectMapper,
            ToolCallLogService toolCallLogService,
            AuditService auditService,
            OpsPilotTelemetry telemetry) {
        this(
                repository,
                approvalTaskService,
                toolRegistryService,
                toolAuthorizationService,
                fingerprintService,
                executorRegistry,
                executionLock,
                properties,
                objectMapper,
                toolCallLogService,
                auditService,
                telemetry,
                Clock.systemUTC());
    }

    /**
     * 创建可注入时钟的审批执行服务，供执行租约和过期边界测试使用。
     *
     * @param repository 审批任务仓储
     * @param approvalTaskService 审批任务服务
     * @param toolRegistryService 工具注册中心
     * @param toolAuthorizationService 工具权限守卫
     * @param fingerprintService 审批指纹服务
     * @param executorRegistry 获批工具执行器注册表
     * @param executionLock 审批执行锁
     * @param properties 审批配置
     * @param objectMapper JSON 映射器
     * @param clock 业务时间来源
     */
    ApprovalExecutionService(
            ApprovalTaskRepository repository,
            ApprovalTaskService approvalTaskService,
            ToolRegistryService toolRegistryService,
            ToolAuthorizationService toolAuthorizationService,
            ApprovalFingerprintService fingerprintService,
            ApprovedToolExecutorRegistry executorRegistry,
            ApprovalExecutionLock executionLock,
            ApprovalProperties properties,
            ObjectMapper objectMapper,
            ToolCallLogService toolCallLogService,
            Clock clock) {
        this(
                repository,
                approvalTaskService,
                toolRegistryService,
                toolAuthorizationService,
                fingerprintService,
                executorRegistry,
                executionLock,
                properties,
                objectMapper,
                toolCallLogService,
                null,
                OpsPilotTelemetry.noOp(),
                clock);
    }

    /**
     * 创建可注入时钟、审计和可观测性组件的审批执行服务。
     *
     * @param repository 审批任务仓储
     * @param approvalTaskService 审批任务服务
     * @param toolRegistryService 工具注册中心
     * @param toolAuthorizationService 工具权限守卫
     * @param fingerprintService 审批指纹服务
     * @param executorRegistry 获批工具执行器注册表
     * @param executionLock 审批执行锁
     * @param properties 审批配置
     * @param objectMapper JSON 映射器
     * @param toolCallLogService 工具调用日志服务
     * @param auditService 审计服务；脱离 Spring 的测试场景可以为空
     * @param telemetry 可观测性组件
     * @param clock 业务时钟
     */
    ApprovalExecutionService(
            ApprovalTaskRepository repository,
            ApprovalTaskService approvalTaskService,
            ToolRegistryService toolRegistryService,
            ToolAuthorizationService toolAuthorizationService,
            ApprovalFingerprintService fingerprintService,
            ApprovedToolExecutorRegistry executorRegistry,
            ApprovalExecutionLock executionLock,
            ApprovalProperties properties,
            ObjectMapper objectMapper,
            ToolCallLogService toolCallLogService,
            AuditService auditService,
            OpsPilotTelemetry telemetry,
            Clock clock) {
        this.repository = repository;
        this.approvalTaskService = approvalTaskService;
        this.toolRegistryService = toolRegistryService;
        this.toolAuthorizationService = toolAuthorizationService;
        this.fingerprintService = fingerprintService;
        this.executorRegistry = executorRegistry;
        this.executionLock = executionLock;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.toolCallLogService = toolCallLogService;
        this.auditService = auditService;
        this.telemetry = telemetry;
        this.clock = clock;
    }

    /**
     * 执行一个已经批准的写工具任务。
     *
     * <p>该接口不接收工具参数，实际参数始终来自审批任务。已成功任务重复执行时直接返回原任务，
     * 失败任务可以在有效期内重试并继续向下游传递同一个审批任务标识。</p>
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @return 执行完成后的审批任务
     */
    public ApprovalTask execute(Authentication authentication, UUID projectId, UUID taskId) {
        return execute(authentication, projectId, taskId, null);
    }

    /**
     * 执行一个已经批准的写工具任务，并把实际执行日志关联到 Agent 会话。
     *
     * <p>审批接口使用的三参数重载会保持原有行为；Agent 工具调用使用本重载，把会话标识
     * 传给底层工具日志，便于在一次 Agent 对话中同时查看“发起审批”和“获批执行”两条审计记录。</p>
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @param conversationId Agent 会话标识，可以为空
     * @return 执行完成后的审批任务
     */
    public ApprovalTask execute(
            Authentication authentication,
            UUID projectId,
            UUID taskId,
            UUID conversationId) {
        long startedNanos = System.nanoTime();
        Observation observation = telemetry.startObservation(
                "opspilot.approval.operation",
                "approval execute",
                Map.of("operation", "execute"),
                Map.of(
                        "project.id", projectId == null ? "" : projectId.toString(),
                        "approval.task.id", taskId == null ? "" : taskId.toString(),
                        "conversation.id", conversationId == null ? "" : conversationId.toString()));
        String outcome = ErrorCode.INTERNAL_ERROR.code();
        Throwable failure = null;
        try (Observation.Scope ignored = observation.openScope()) {
            ApprovalTask task = executeObserved(authentication, projectId, taskId, conversationId);
            outcome = task.status().name();
            return task;
        } catch (RuntimeException exception) {
            failure = exception;
            outcome = exception instanceof BusinessException businessException
                    ? businessException.getErrorCode().code()
                    : ErrorCode.INTERNAL_ERROR.code();
            throw exception;
        } finally {
            telemetry.recordApprovalOperation(
                    "execute", outcome, System.nanoTime() - startedNanos, null);
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 执行审批任务的原始锁和状态机逻辑。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @param conversationId 可选 Agent 会话标识
     * @return 执行完成或此前已执行的审批任务
     */
    private ApprovalTask executeObserved(
            Authentication authentication,
            UUID projectId,
            UUID taskId,
            UUID conversationId) {
        ApprovalTask initial = approvalTaskService.requireProjectTask(projectId, taskId);
        approvalTaskService.requireParticipantAccess(authentication, projectId, initial);
        ToolDefinition initialDefinition = toolRegistryService.get(initial.toolName());
        try {
            toolAuthorizationService.requirePermission(authentication, projectId, initialDefinition);
        } catch (BusinessException exception) {
            toolCallLogService.denied(
                    null,
                    initial.toolName(),
                    objectMapper.convertValue(initial.requestArguments(), new TypeReference<>() {
                    }),
                    exception.getMessage());
            throw exception;
        }
        if (initial.status() == ApprovalStatus.EXECUTED) {
            return initial;
        }
        String lockToken = executionLock.tryAcquire(taskId, properties.executionLockTtl())
                .orElseThrow(() -> new BusinessException(ErrorCode.APPROVAL_EXECUTION_IN_PROGRESS));
        try {
            return executeWithLock(authentication, projectId, taskId, conversationId);
        } finally {
            executionLock.release(taskId, lockToken);
        }
    }

    /**
     * 在持有分布式锁期间复核状态、权限和指纹并调用具体执行器。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @param conversationId Agent 会话标识，可以为空
     * @return 执行完成后的任务
     */
    private ApprovalTask executeWithLock(
            Authentication authentication,
            UUID projectId,
            UUID taskId,
            UUID conversationId) {
        ApprovalTask task = approvalTaskService.requireProjectTask(projectId, taskId);
        if (task.status() == ApprovalStatus.EXECUTED) {
            return task;
        }
        Instant now = clock.instant();
        if (!task.expiresAt().isAfter(now)) {
            repository.markExpired(task.id(), now);
            throw new BusinessException(ErrorCode.APPROVAL_EXPIRED);
        }
        requireExecutableStatus(task, now);

        Map<String, Object> arguments = objectMapper.convertValue(
                task.requestArguments(),
                new TypeReference<>() {
                });
        ToolDefinition definition = toolRegistryService.validateInvocation(task.toolName(), arguments);
        if (definition.operationType() != ToolOperationType.WRITE_REQUIRES_APPROVAL) {
            throw new BusinessException(ErrorCode.APPROVAL_REQUEST_CHANGED);
        }
        toolAuthorizationService.requirePermission(authentication, projectId, definition);
        verifyFingerprints(task, definition);
        ApprovedToolExecutor executor = executorRegistry.require(task.toolName());

        Instant leaseUntil = now.plus(properties.executionLease());
        if (repository.claimExecution(task.id(), now, leaseUntil) != 1) {
            ApprovalTask current = approvalTaskService.requireProjectTask(projectId, taskId);
            if (current.status() == ApprovalStatus.EXECUTED) {
                return current;
            }
            throw new BusinessException(ErrorCode.APPROVAL_EXECUTION_IN_PROGRESS);
        }
        ApprovalTask claimed = approvalTaskService.requireProjectTask(projectId, taskId);
        UUID toolCallLogId = null;
        Instant toolStartedAt = clock.instant();
        try {
            toolCallLogId = toolCallLogService.start(
                    conversationId,
                    claimed.toolName(),
                    objectMapper.convertValue(claimed.requestArguments(), new TypeReference<>() {
                    }));
            JsonNode result = executor.execute(claimed);
            if (repository.markExecuted(task.id(), result, clock.instant()) != 1) {
                throw new BusinessException(ErrorCode.APPROVAL_STATE_CONFLICT);
            }
            toolCallLogService.success(toolCallLogId, toolStartedAt);
            ApprovalTask executed = approvalTaskService.requireProjectTask(projectId, taskId);
            recordAuditSafely(
                    authentication,
                    projectId,
                    "APPROVAL_EXECUTED",
                    executed,
                    "高风险工具已按审批固化参数执行，工具：" + executed.toolName());
            return executed;
        } catch (BusinessException exception) {
            repository.markExecutionFailed(task.id(), safeFailure(exception.getMessage()), clock.instant());
            if (toolCallLogId != null) {
                toolCallLogService.failure(toolCallLogId, "FAILED", toolStartedAt, exception.getMessage());
            }
            recordAuditSafely(
                    authentication,
                    projectId,
                    "APPROVAL_EXECUTION_FAILED",
                    task,
                    "高风险工具执行失败，错误码：" + exception.getErrorCode().code());
            throw exception;
        } catch (Exception exception) {
            log.error("获批工具执行失败，审批任务标识：{}，工具：{}", task.id(), task.toolName(), exception);
            repository.markExecutionFailed(task.id(), "工具执行失败，请稍后使用原幂等请求重试", clock.instant());
            if (toolCallLogId != null) {
                toolCallLogService.failure(toolCallLogId, "FAILED", toolStartedAt, "工具执行失败");
            }
            recordAuditSafely(
                    authentication,
                    projectId,
                    "APPROVAL_EXECUTION_FAILED",
                    task,
                    "高风险工具执行失败");
            throw new BusinessException(ErrorCode.APPROVAL_EXECUTION_FAILED);
        }
    }

    /**
     * 以尽力而为方式记录审批执行审计事件。
     *
     * <p>下游副作用已经发生后，审计存储异常不能把成功结果改写成业务失败，否则调用方重试
     * 可能造成不必要的重复请求。工具自身仍由审批任务标识保证幂等。</p>
     */
    private void recordAuditSafely(
            Authentication authentication,
            UUID projectId,
            String action,
            ApprovalTask task,
            String summary) {
        if (auditService == null) {
            return;
        }
        try {
            auditService.record(
                    authentication,
                    projectId,
                    action,
                    "APPROVAL_TASK",
                    task.id().toString(),
                    summary);
        } catch (RuntimeException exception) {
            log.error("审批执行审计事件写入失败，action={}，taskId={}", action, task.id(), exception);
        }
    }

    /**
     * 校验任务状态允许领取执行。
     *
     * @param task 当前审批任务
     * @param now 当前时间
     * @throws BusinessException 尚未批准、已经拒绝、过期或正在执行时抛出
     */
    private void requireExecutableStatus(ApprovalTask task, Instant now) {
        ApprovalStatus status = task.status();
        if (status == ApprovalStatus.APPROVED || status == ApprovalStatus.EXECUTION_FAILED) {
            return;
        }
        if (status == ApprovalStatus.EXPIRED) {
            throw new BusinessException(ErrorCode.APPROVAL_EXPIRED);
        }
        if (status == ApprovalStatus.EXECUTING) {
            if (task.executionLeaseUntil() != null && !task.executionLeaseUntil().isAfter(now)) {
                return;
            }
            throw new BusinessException(ErrorCode.APPROVAL_EXECUTION_IN_PROGRESS);
        }
        throw new BusinessException(ErrorCode.APPROVAL_STATE_CONFLICT);
    }

    /**
     * 复核审批参数和工具安全契约在申请后没有发生变化。
     *
     * @param task 审批任务
     * @param definition 当前工具定义
     * @throws BusinessException 任一摘要不一致时抛出
     */
    private void verifyFingerprints(ApprovalTask task, ToolDefinition definition) {
        String currentRequestHash = fingerprintService.requestHash(task.toolName(), task.requestArguments());
        String currentContractHash = fingerprintService.toolContractHash(definition);
        if (!task.requestHash().equals(currentRequestHash)
                || !task.toolContractHash().equals(currentContractHash)) {
            throw new BusinessException(ErrorCode.APPROVAL_REQUEST_CHANGED);
        }
    }

    /**
     * 将下游异常信息收敛为可安全保存的短摘要。
     *
     * @param message 原始异常消息
     * @return 最长 1000 个字符的摘要
     */
    private String safeFailure(String message) {
        String normalized = message == null || message.isBlank() ? "工具执行失败" : message.trim();
        return normalized.length() <= MAX_FAILURE_LENGTH
                ? normalized
                : normalized.substring(0, MAX_FAILURE_LENGTH);
    }
}
