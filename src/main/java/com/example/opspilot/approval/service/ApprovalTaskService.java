package com.example.opspilot.approval.service;

import com.example.opspilot.approval.ApprovalAuthorizationService;
import com.example.opspilot.approval.config.ApprovalProperties;
import com.example.opspilot.approval.domain.ApprovalStatus;
import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.approval.execution.ApprovedToolExecutorRegistry;
import com.example.opspilot.approval.repository.ApprovalTaskRepository;
import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.auth.service.ProjectAuthorizationService;
import com.example.opspilot.audit.service.AuditService;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.example.opspilot.tool.ToolAuthorizationService;
import com.example.opspilot.tool.ToolOperationType;
import com.example.opspilot.tool.domain.ToolDefinition;
import com.example.opspilot.tool.service.ToolRegistryService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.Observation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 高风险工具审批任务应用服务。
 *
 * <p>服务负责申请幂等、项目权限、工具参数校验、过期处理和审批状态转换。创建后工具参数不可修改，
 * 执行服务只能读取保存的 JSON，从业务入口上阻断“审批一组参数、执行另一组参数”的风险。</p>
 */
@Service
public class ApprovalTaskService {

    private static final int MAX_RECENT_TASKS = 200;
    private static final Logger log = LoggerFactory.getLogger(ApprovalTaskService.class);
    private static final Pattern IDEMPOTENCY_KEY_PATTERN = Pattern.compile(
            "[A-Za-z0-9][A-Za-z0-9._:-]{7,99}");

    private final ApprovalTaskRepository repository;
    private final ToolRegistryService toolRegistryService;
    private final ToolAuthorizationService toolAuthorizationService;
    private final ApprovalAuthorizationService approvalAuthorizationService;
    private final ProjectAuthorizationService projectAuthorizationService;
    private final ApprovalFingerprintService fingerprintService;
    private final ApprovedToolExecutorRegistry executorRegistry;
    private final ApprovalProperties properties;
    private final ObjectMapper objectMapper;
    private final AuditService auditService;
    private final OpsPilotTelemetry telemetry;
    private final Clock clock;

    /**
     * 创建审批任务应用服务，生产运行时使用系统 UTC 时钟。
     *
     * @param repository 审批任务仓储
     * @param toolRegistryService 工具注册中心
     * @param toolAuthorizationService 工具申请权限守卫
     * @param approvalAuthorizationService 审批决定权限守卫
     * @param projectAuthorizationService 项目权限服务
     * @param fingerprintService 审批指纹服务
     * @param executorRegistry 获批工具执行器注册表
     * @param properties 审批配置
     * @param objectMapper JSON 映射器
     * @param auditService 关键审批状态审计服务
     * @param telemetry 审批指标和 OpenTelemetry 业务跨度组件
     */
    @Autowired
    public ApprovalTaskService(
            ApprovalTaskRepository repository,
            ToolRegistryService toolRegistryService,
            ToolAuthorizationService toolAuthorizationService,
            ApprovalAuthorizationService approvalAuthorizationService,
            ProjectAuthorizationService projectAuthorizationService,
            ApprovalFingerprintService fingerprintService,
            ApprovedToolExecutorRegistry executorRegistry,
            ApprovalProperties properties,
            ObjectMapper objectMapper,
            AuditService auditService,
            OpsPilotTelemetry telemetry) {
        this(
                repository,
                toolRegistryService,
                toolAuthorizationService,
                approvalAuthorizationService,
                projectAuthorizationService,
                fingerprintService,
                executorRegistry,
                properties,
                objectMapper,
                auditService,
                telemetry,
                Clock.systemUTC());
    }

    /**
     * 创建可注入时钟的审批任务服务，供时间边界测试使用。
     *
     * @param repository 审批任务仓储
     * @param toolRegistryService 工具注册中心
     * @param toolAuthorizationService 工具申请权限守卫
     * @param approvalAuthorizationService 审批决定权限守卫
     * @param projectAuthorizationService 项目权限服务
     * @param fingerprintService 审批指纹服务
     * @param executorRegistry 获批工具执行器注册表
     * @param properties 审批配置
     * @param objectMapper JSON 映射器
     * @param clock 业务时间来源
     */
    ApprovalTaskService(
            ApprovalTaskRepository repository,
            ToolRegistryService toolRegistryService,
            ToolAuthorizationService toolAuthorizationService,
            ApprovalAuthorizationService approvalAuthorizationService,
            ProjectAuthorizationService projectAuthorizationService,
            ApprovalFingerprintService fingerprintService,
            ApprovedToolExecutorRegistry executorRegistry,
            ApprovalProperties properties,
            ObjectMapper objectMapper,
            Clock clock) {
        this(
                repository,
                toolRegistryService,
                toolAuthorizationService,
                approvalAuthorizationService,
                projectAuthorizationService,
                fingerprintService,
                executorRegistry,
                properties,
                objectMapper,
                null,
                OpsPilotTelemetry.noOp(),
                clock);
    }

    /**
     * 创建可注入时钟、审计和可观测性组件的审批任务服务。
     *
     * @param repository 审批任务仓储
     * @param toolRegistryService 工具注册中心
     * @param toolAuthorizationService 工具申请权限守卫
     * @param approvalAuthorizationService 审批决定权限守卫
     * @param projectAuthorizationService 项目权限服务
     * @param fingerprintService 审批指纹服务
     * @param executorRegistry 获批工具执行器注册表
     * @param properties 审批配置
     * @param objectMapper JSON 映射器
     * @param auditService 审计服务；脱离 Spring 的测试场景可以为空
     * @param telemetry 可观测性组件
     * @param clock 业务时间来源
     */
    ApprovalTaskService(
            ApprovalTaskRepository repository,
            ToolRegistryService toolRegistryService,
            ToolAuthorizationService toolAuthorizationService,
            ApprovalAuthorizationService approvalAuthorizationService,
            ProjectAuthorizationService projectAuthorizationService,
            ApprovalFingerprintService fingerprintService,
            ApprovedToolExecutorRegistry executorRegistry,
            ApprovalProperties properties,
            ObjectMapper objectMapper,
            AuditService auditService,
            OpsPilotTelemetry telemetry,
            Clock clock) {
        this.repository = repository;
        this.toolRegistryService = toolRegistryService;
        this.toolAuthorizationService = toolAuthorizationService;
        this.approvalAuthorizationService = approvalAuthorizationService;
        this.projectAuthorizationService = projectAuthorizationService;
        this.fingerprintService = fingerprintService;
        this.executorRegistry = executorRegistry;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.auditService = auditService;
        this.telemetry = telemetry;
        this.clock = clock;
    }

    /**
     * 为一个需要审批的写工具创建待决策任务。
     *
     * <p>相同用户在相同项目中使用相同幂等键和参数重复请求时返回原任务；幂等键相同但参数不同
     * 会返回冲突，防止调用方无意中复用键并覆盖已经审核的内容。</p>
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param toolName 工具稳定名称
     * @param arguments 工具调用参数
     * @param requestSummary 面向审批人的请求摘要
     * @param idempotencyKey 调用方幂等键
     * @return 新建或已存在的审批任务
     */
    public ApprovalTask create(
            Authentication authentication,
            UUID projectId,
            String toolName,
            Map<String, Object> arguments,
            String requestSummary,
            String idempotencyKey) {
        long startedNanos = System.nanoTime();
        Observation observation = telemetry.startObservation(
                "opspilot.approval.operation",
                "approval create",
                Map.of("operation", "create"),
                Map.of(
                        "project.id", projectId == null ? "" : projectId.toString(),
                        "tool.name", toolName == null ? "" : toolName));
        String outcome = ErrorCode.INTERNAL_ERROR.code();
        Throwable failure = null;
        try (Observation.Scope ignored = observation.openScope()) {
            ApprovalTask task = createInternal(
                    authentication,
                    projectId,
                    toolName,
                    arguments,
                    requestSummary,
                    idempotencyKey);
            outcome = task.status().name();
            observation.highCardinalityKeyValue("approval.task.id", task.id().toString());
            return task;
        } catch (RuntimeException exception) {
            failure = exception;
            outcome = exception instanceof BusinessException businessException
                    ? businessException.getErrorCode().code()
                    : ErrorCode.INTERNAL_ERROR.code();
            throw exception;
        } finally {
            telemetry.recordApprovalOperation(
                    "create", outcome, System.nanoTime() - startedNanos, null);
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 执行审批任务创建和幂等重放的原始业务逻辑。
     *
     * @param authentication 当前用户身份
     * @param projectId 项目标识
     * @param toolName 工具名称
     * @param arguments 固化的工具参数
     * @param requestSummary 审批摘要
     * @param idempotencyKey 调用方幂等键
     * @return 新建或已存在的审批任务
     */
    private ApprovalTask createInternal(
            Authentication authentication,
            UUID projectId,
            String toolName,
            Map<String, Object> arguments,
            String requestSummary,
            String idempotencyKey) {
        ToolDefinition definition = toolRegistryService.validateInvocation(toolName, arguments);
        if (definition.operationType() != ToolOperationType.WRITE_REQUIRES_APPROVAL) {
            throw new BusinessException(ErrorCode.APPROVAL_NOT_REQUIRED);
        }
        executorRegistry.require(definition.name());
        toolAuthorizationService.requirePermission(authentication, projectId, definition);
        UUID requesterId = projectAuthorizationService.currentUserId(authentication);
        JsonNode argumentNode = objectMapper.valueToTree(arguments == null ? Map.of() : arguments);
        String requestHash = fingerprintService.requestHash(definition.name(), argumentNode);
        String normalizedSummary = normalizeRequestSummary(requestSummary);
        String normalizedIdempotencyKey = normalizeIdempotencyKey(idempotencyKey);

        ApprovalTask existing = repository.findByIdempotencyKey(
                        projectId,
                        requesterId,
                        definition.name(),
                        normalizedIdempotencyKey)
                .orElse(null);
        if (existing != null) {
            return verifyIdempotentReplay(existing, requestHash);
        }

        Instant now = clock.instant();
        ApprovalTask task = new ApprovalTask(
                UUID.randomUUID(),
                projectId,
                requesterId,
                definition.id(),
                definition.name(),
                normalizedSummary,
                argumentNode,
                requestHash,
                fingerprintService.toolContractHash(definition),
                normalizedIdempotencyKey,
                ApprovalStatus.PENDING,
                now.plus(properties.taskValidity()),
                null,
                null,
                null,
                null,
                0,
                null,
                null,
                null,
                now,
                now);
        try {
            repository.insert(task);
            recordAuditSafely(
                    authentication,
                    projectId,
                    "APPROVAL_CREATED",
                    task,
                    "已创建高风险工具审批任务，工具：" + task.toolName());
            return task;
        } catch (DuplicateKeyException exception) {
            ApprovalTask raced = repository.findByIdempotencyKey(
                            projectId,
                            requesterId,
                            definition.name(),
                            normalizedIdempotencyKey)
                    .orElseThrow(() -> exception);
            return verifyIdempotentReplay(raced, requestHash);
        }
    }

    /**
     * 查询项目最近的审批任务。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @return 最近任务列表
     */
    public List<ApprovalTask> list(Authentication authentication, UUID projectId) {
        requireProjectRead(authentication, projectId);
        Instant now = clock.instant();
        UUID currentUserId = projectAuthorizationService.currentUserId(authentication);
        boolean canDecide = projectAuthorizationService.hasPermission(
                authentication,
                projectId,
                PermissionCode.APPROVAL_DECIDE);
        List<ApprovalTask> tasks = repository.findRecentByProject(projectId, MAX_RECENT_TASKS);
        tasks.stream()
                .filter(task -> canExpire(task, now))
                .forEach(task -> repository.markExpired(task.id(), now));
        return repository.findRecentByProject(projectId, MAX_RECENT_TASKS).stream()
                .filter(task -> canDecide || task.requesterId().equals(currentUserId))
                .toList();
    }

    /**
     * 查询指定项目中的一个审批任务，并及时固化过期状态。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @return 审批任务
     */
    public ApprovalTask get(Authentication authentication, UUID projectId, UUID taskId) {
        requireProjectRead(authentication, projectId);
        ApprovalTask task = requireProjectTask(projectId, taskId);
        requireParticipantAccess(authentication, projectId, task);
        Instant now = clock.instant();
        if (canExpire(task, now)) {
            repository.markExpired(task.id(), now);
            return requireProjectTask(projectId, taskId);
        }
        return task;
    }

    /**
     * 批准一个仍在有效期内的待决策任务。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @param reason 审批理由，可为空
     * @return 更新后的审批任务
     */
    public ApprovalTask approve(
            Authentication authentication,
            UUID projectId,
            UUID taskId,
            String reason) {
        return decide(authentication, projectId, taskId, reason, ApprovalStatus.APPROVED);
    }

    /**
     * 拒绝一个仍在有效期内的待决策任务。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @param reason 拒绝理由，必须填写
     * @return 更新后的审批任务
     */
    public ApprovalTask reject(
            Authentication authentication,
            UUID projectId,
            UUID taskId,
            String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "拒绝审批时必须填写理由");
        }
        return decide(authentication, projectId, taskId, reason, ApprovalStatus.REJECTED);
    }

    /**
     * 按项目边界查询任务，供执行服务复用。
     *
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @return 与项目匹配的审批任务
     * @throws BusinessException 任务不存在或不属于目标项目时抛出
     */
    public ApprovalTask requireProjectTask(UUID projectId, UUID taskId) {
        ApprovalTask task = repository.findById(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.APPROVAL_TASK_NOT_FOUND));
        if (!projectId.equals(task.projectId())) {
            throw new BusinessException(ErrorCode.APPROVAL_TASK_NOT_FOUND);
        }
        return task;
    }

    /**
     * 查询当前 Agent 用户可以看到的已批准写工具任务。
     *
     * <p>审批是按“项目、申请人、工具和固定参数”授予的，而不是给整个项目授予永久写权限。
     * 因此这里严格按当前认证用户过滤任务，并把查询结果交给编排器用于补充工具目录状态说明。
     * 未提供认证上下文时不返回任何批准任务，避免无用户归属的后台调用意外获得写权限。</p>
     *
     * @param authentication Agent 当前认证信息
     * @param projectId 工具所属项目
     * @return 当前用户可见的批准任务
     */
    public List<ApprovalTask> findAgentVisibleApprovedTasks(
            Authentication authentication,
            UUID projectId) {
        if (authentication == null || projectId == null) {
            return List.of();
        }
        UUID requesterId = projectAuthorizationService.currentUserId(authentication);
        return repository.findAgentVisibleByProjectAndRequester(
                projectId,
                requesterId,
                clock.instant());
    }

    /**
     * 查找 Agent 本次调用对应的已批准任务。
     *
     * <p>模型必须使用审批时的原始参数才能命中任务。方法只返回批准、失败可重试或已经执行
     * 的任务；已经执行的任务由执行服务直接返回历史结果，从而保证 Agent 重试不会产生第二次
     * 外部副作用。参数摘要使用与创建审批任务相同的指纹服务生成，字段顺序不会影响匹配。</p>
     *
     * @param authentication Agent 当前认证信息
     * @param projectId 工具所属项目
     * @param toolName 工具稳定名称
     * @param arguments 本次模型提交的工具参数
     * @return 匹配到的已批准任务；没有匹配时返回空
     */
    public Optional<ApprovalTask> findAgentExecutableTask(
            Authentication authentication,
            UUID projectId,
            String toolName,
            Map<String, Object> arguments) {
        if (authentication == null || projectId == null || toolName == null || toolName.isBlank()) {
            return Optional.empty();
        }
        UUID requesterId = projectAuthorizationService.currentUserId(authentication);
        JsonNode argumentNode = objectMapper.valueToTree(arguments == null ? Map.of() : arguments);
        String requestHash = fingerprintService.requestHash(toolName, argumentNode);
        return repository.findAgentExecutable(
                projectId,
                requesterId,
                toolName,
                requestHash,
                clock.instant());
    }

    /**
     * 校验当前用户是任务申请人或拥有项目审批权限。
     *
     * <p>审批参数可能包含内部服务名称和处置细节，因此普通项目成员不能查看或触发他人的任务。</p>
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param task 审批任务
     * @throws BusinessException 当前用户既不是申请人也没有审批权限时抛出
     */
    public void requireParticipantAccess(
            Authentication authentication,
            UUID projectId,
            ApprovalTask task) {
        UUID currentUserId = projectAuthorizationService.currentUserId(authentication);
        boolean canDecide = projectAuthorizationService.hasPermission(
                authentication,
                projectId,
                PermissionCode.APPROVAL_DECIDE);
        if (!task.requesterId().equals(currentUserId) && !canDecide) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }

    /**
     * 验证一次幂等重放是否与原请求完全一致。
     *
     * @param existing 原审批任务
     * @param requestHash 本次请求摘要
     * @return 原审批任务
     * @throws BusinessException 幂等键对应的参数发生变化时抛出
     */
    private ApprovalTask verifyIdempotentReplay(ApprovalTask existing, String requestHash) {
        if (!existing.requestHash().equals(requestHash)) {
            throw new BusinessException(ErrorCode.APPROVAL_IDEMPOTENCY_CONFLICT);
        }
        return existing;
    }

    /**
     * 执行批准或拒绝的公共状态转换逻辑。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @param reason 决策理由
     * @param targetStatus 目标状态
     * @return 更新后的任务
     */
    private ApprovalTask decide(
            Authentication authentication,
            UUID projectId,
            UUID taskId,
            String reason,
            ApprovalStatus targetStatus) {
        String operation = targetStatus == ApprovalStatus.APPROVED ? "approve" : "reject";
        long startedNanos = System.nanoTime();
        Observation observation = telemetry.startObservation(
                "opspilot.approval.operation",
                "approval " + operation,
                Map.of("operation", operation),
                Map.of(
                        "project.id", projectId == null ? "" : projectId.toString(),
                        "approval.task.id", taskId == null ? "" : taskId.toString()));
        String outcome = ErrorCode.INTERNAL_ERROR.code();
        Throwable failure = null;
        Long waitingMillis = null;
        try (Observation.Scope ignored = observation.openScope()) {
            ApprovalTask task = decideInternal(
                    authentication, projectId, taskId, reason, targetStatus);
            outcome = task.status().name();
            waitingMillis = Math.max(0L, Duration.between(task.createdAt(), clock.instant()).toMillis());
            recordAuditSafely(
                    authentication,
                    projectId,
                    targetStatus == ApprovalStatus.APPROVED
                            ? "APPROVAL_APPROVED"
                            : "APPROVAL_REJECTED",
                    task,
                    "审批任务状态已变更为 " + task.status());
            return task;
        } catch (RuntimeException exception) {
            failure = exception;
            outcome = exception instanceof BusinessException businessException
                    ? businessException.getErrorCode().code()
                    : ErrorCode.INTERNAL_ERROR.code();
            throw exception;
        } finally {
            telemetry.recordApprovalOperation(
                    operation,
                    outcome,
                    System.nanoTime() - startedNanos,
                    waitingMillis);
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 执行批准或拒绝的状态校验和数据库条件更新。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @param reason 审批理由
     * @param targetStatus 目标状态
     * @return 状态更新后的审批任务
     */
    private ApprovalTask decideInternal(
            Authentication authentication,
            UUID projectId,
            UUID taskId,
            String reason,
            ApprovalStatus targetStatus) {
        approvalAuthorizationService.requireDecisionPermission(authentication, projectId);
        ApprovalTask task = requireProjectTask(projectId, taskId);
        UUID decisionBy = projectAuthorizationService.currentUserId(authentication);
        if (!properties.allowSelfApproval() && task.requesterId().equals(decisionBy)) {
            throw new BusinessException(ErrorCode.APPROVAL_SELF_DECISION_FORBIDDEN);
        }
        Instant now = clock.instant();
        if (!task.expiresAt().isAfter(now)) {
            repository.markExpired(task.id(), now);
            throw new BusinessException(ErrorCode.APPROVAL_EXPIRED);
        }
        String normalizedReason = normalizeReason(reason);
        if (repository.decide(task.id(), targetStatus, decisionBy, normalizedReason, now) != 1) {
            ApprovalTask current = requireProjectTask(projectId, taskId);
            if (current.status() == ApprovalStatus.EXPIRED) {
                throw new BusinessException(ErrorCode.APPROVAL_EXPIRED);
            }
            throw new BusinessException(ErrorCode.APPROVAL_STATE_CONFLICT);
        }
        return requireProjectTask(projectId, taskId);
    }

    /**
     * 以尽力而为方式写入审批审计事件。
     *
     * <p>审批任务已经成功写入或完成状态转换后，审计存储暂时不可用不应让调用方误以为
     * 业务操作失败并重复提交。失败会记录到应用日志，由数据库和可观测性告警继续跟踪。</p>
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param action 稳定审计操作名称
     * @param task 审批任务
     * @param summary 不包含完整参数的安全摘要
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
            log.error("审批审计事件写入失败，action={}，taskId={}", action, task.id(), exception);
        }
    }

    /**
     * 校验当前身份具备项目读取权限。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @throws BusinessException 没有读取权限时抛出
     */
    private void requireProjectRead(Authentication authentication, UUID projectId) {
        if (!projectAuthorizationService.canRead(authentication, projectId)) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }

    /**
     * 判断任务是否已经到期且仍处于可过期状态。
     *
     * @param task 审批任务
     * @param now 当前时间
     * @return 需要更新为已过期时返回 {@code true}
     */
    private boolean canExpire(ApprovalTask task, Instant now) {
        return !task.expiresAt().isAfter(now)
                && (task.status() == ApprovalStatus.PENDING
                || task.status() == ApprovalStatus.APPROVED
                || task.status() == ApprovalStatus.EXECUTION_FAILED
                || (task.status() == ApprovalStatus.EXECUTING
                && task.executionLeaseUntil() != null
                && !task.executionLeaseUntil().isAfter(now)));
    }

    /**
     * 规范化审批理由并限制数据库字段长度。
     *
     * @param reason 原始理由
     * @return 去除首尾空白后的理由；空白理由返回 {@code null}
     * @throws BusinessException 理由超过 500 个字符时抛出
     */
    private String normalizeReason(String reason) {
        String normalized = reason == null ? "" : reason.trim();
        if (normalized.length() > 500) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "审批理由不能超过 500 个字符");
        }
        return normalized.isEmpty() ? null : normalized;
    }

    /**
     * 校验并规范化审批请求摘要。
     *
     * @param requestSummary 原始请求摘要
     * @return 去除首尾空白后的非空摘要
     * @throws BusinessException 摘要为空或超过 1000 个字符时抛出
     */
    private String normalizeRequestSummary(String requestSummary) {
        String normalized = requestSummary == null ? "" : requestSummary.trim();
        if (normalized.isEmpty() || normalized.length() > 1000) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "审批请求摘要长度必须在 1 到 1000 个字符之间");
        }
        return normalized;
    }

    /**
     * 校验并规范化业务幂等键。
     *
     * @param idempotencyKey 原始幂等键
     * @return 去除首尾空白后的幂等键
     * @throws BusinessException 幂等键不满足稳定标识格式时抛出
     */
    private String normalizeIdempotencyKey(String idempotencyKey) {
        String normalized = idempotencyKey == null ? "" : idempotencyKey.trim();
        if (!IDEMPOTENCY_KEY_PATTERN.matcher(normalized).matches()) {
            throw new BusinessException(
                    ErrorCode.INVALID_REQUEST,
                    "审批幂等键必须为 8 到 100 个字母、数字、点、下划线、冒号或短横线");
        }
        return normalized;
    }
}
