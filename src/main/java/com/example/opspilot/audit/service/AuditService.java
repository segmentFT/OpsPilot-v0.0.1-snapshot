package com.example.opspilot.audit.service;

import com.example.opspilot.audit.domain.AuditEvent;
import com.example.opspilot.audit.repository.AuditRepository;
import com.example.opspilot.auth.service.ProjectAuthorizationService;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * 关键业务行为审计服务。
 *
 * <p>服务对操作名称、资源字段和摘要统一做长度限制，并提供统一的异常脱敏策略。
 * Agent、会话和审批模块应通过该服务写入审计事件，避免各模块自行拼接不一致的记录。</p>
 */
@Service
public class AuditService {

    private static final int MAX_ACTION_LENGTH = 100;
    private static final int MAX_RESOURCE_TYPE_LENGTH = 100;
    private static final int MAX_RESOURCE_ID_LENGTH = 100;
    private static final int MAX_DETAIL_LENGTH = 2_000;
    private static final int MAX_QUERY_LIMIT = 200;

    private final AuditRepository repository;
    private final ProjectAuthorizationService projectAuthorizationService;
    private final OpsPilotTelemetry telemetry;
    private final Clock clock;

    /**
     * 创建使用系统 UTC 时钟的审计服务。
     *
     * @param repository 审计仓储
     * @param projectAuthorizationService 用户身份解析服务
     */
    @Autowired
    public AuditService(
            AuditRepository repository,
            ProjectAuthorizationService projectAuthorizationService,
            OpsPilotTelemetry telemetry) {
        this(repository, projectAuthorizationService, telemetry, Clock.systemUTC());
    }

    /**
     * 创建可注入时钟的审计服务，供测试固定事件时间。
     *
     * @param repository 审计仓储
     * @param projectAuthorizationService 用户身份解析服务
     * @param clock 业务时间来源
     */
    AuditService(
            AuditRepository repository,
            ProjectAuthorizationService projectAuthorizationService,
            Clock clock) {
        this(repository, projectAuthorizationService, OpsPilotTelemetry.noOp(), clock);
    }

    /**
     * 创建可同时注入时间源和链路上下文的审计服务。
     *
     * @param repository 审计仓储
     * @param projectAuthorizationService 用户身份解析服务
     * @param telemetry 当前 trace/span 标识来源
     * @param clock 业务时间来源
     */
    AuditService(
            AuditRepository repository,
            ProjectAuthorizationService projectAuthorizationService,
            OpsPilotTelemetry telemetry,
            Clock clock) {
        this.repository = repository;
        this.projectAuthorizationService = projectAuthorizationService;
        this.telemetry = telemetry;
        this.clock = clock;
    }

    /**
     * 使用当前认证用户记录一条审计事件。
     *
     * @param authentication 当前认证信息
     * @param action 操作名称
     * @param resourceType 资源类型
     * @param resourceId 资源标识
     * @param detailSummary 安全摘要
     * @return 已写入的审计事件
     */
    public AuditEvent record(
            Authentication authentication,
            String action,
            String resourceType,
            String resourceId,
            String detailSummary) {
        return record(
                projectAuthorizationService.currentUserId(authentication),
                null,
                action,
                resourceType,
                resourceId,
                detailSummary);
    }

    /**
     * 使用当前认证用户和项目记录审计事件。
     *
     * @param authentication 当前认证信息
     * @param projectId 关联项目标识
     * @param action 操作名称
     * @param resourceType 资源类型
     * @param resourceId 资源标识
     * @param detailSummary 安全摘要
     * @return 已写入的审计事件
     */
    public AuditEvent record(
            Authentication authentication,
            UUID projectId,
            String action,
            String resourceType,
            String resourceId,
            String detailSummary) {
        return record(
                projectAuthorizationService.currentUserId(authentication),
                projectId,
                action,
                resourceType,
                resourceId,
                detailSummary);
    }

    /**
     * 使用指定操作者记录一条审计事件。
     *
     * <p>系统异步任务可以传入空操作者；用户请求必须通过上面的认证重载方法解析身份。</p>
     *
     * @param actorId 操作者标识，可以为空
     * @param action 操作名称
     * @param resourceType 资源类型
     * @param resourceId 资源标识
     * @param detailSummary 安全摘要
     * @return 已写入的审计事件
     */
    public AuditEvent record(
            UUID actorId,
            String action,
            String resourceType,
            String resourceId,
            String detailSummary) {
        return record(actorId, null, action, resourceType, resourceId, detailSummary);
    }

    /**
     * 使用指定操作者和项目记录一条审计事件。
     *
     * @param actorId 操作者标识，可以为空
     * @param projectId 关联项目标识，可以为空
     * @param action 操作名称
     * @param resourceType 资源类型
     * @param resourceId 资源标识
     * @param detailSummary 安全摘要
     * @return 已写入的审计事件
     */
    public AuditEvent record(
            UUID actorId,
            UUID projectId,
            String action,
            String resourceType,
            String resourceId,
            String detailSummary) {
        String normalizedAction = normalizeRequired(action, MAX_ACTION_LENGTH, "审计操作名称不能为空");
        String normalizedType = normalizeRequired(resourceType, MAX_RESOURCE_TYPE_LENGTH, "审计资源类型不能为空");
        String normalizedResourceId = normalizeOptional(resourceId, MAX_RESOURCE_ID_LENGTH);
        String normalizedDetail = normalizeOptional(detailSummary, MAX_DETAIL_LENGTH);
        OpsPilotTelemetry.TraceIdentifiers trace = telemetry.currentTraceIdentifiers();
        AuditEvent event = new AuditEvent(
                UUID.randomUUID(),
                actorId,
                projectId,
                normalizedAction,
                normalizedType,
                normalizedResourceId,
                normalizedDetail,
                trace.traceId(),
                trace.spanId(),
                clock.instant());
        repository.append(event);
        return event;
    }

    /**
     * 查询最近审计事件。
     *
     * @param limit 最大返回数量
     * @return 审计事件列表
     */
    public List<AuditEvent> recent(Integer limit) {
        return recent(limit, null, null, null);
    }

    /**
     * 按条件查询最近审计事件。
     *
     * @param limit 最大返回数量
     * @param projectId 可选项目标识
     * @param actorId 可选操作者标识
     * @param resourceType 可选资源类型
     * @return 匹配的审计事件
     */
    public List<AuditEvent> recent(
            Integer limit,
            UUID projectId,
            UUID actorId,
            String resourceType) {
        return recent(limit, projectId, actorId, resourceType, null);
    }

    /**
     * 按条件和 OpenTelemetry traceId 查询最近审计事件。
     *
     * @param limit 最大返回数量
     * @param projectId 可选项目标识
     * @param actorId 可选操作者标识
     * @param resourceType 可选资源类型
     * @param traceId 可选链路标识，必须是 32 位十六进制字符串
     * @return 匹配的审计事件
     */
    public List<AuditEvent> recent(
            Integer limit,
            UUID projectId,
            UUID actorId,
            String resourceType,
            String traceId) {
        int normalizedLimit = limit == null ? 50 : limit;
        if (normalizedLimit < 1) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "审计查询数量必须大于 0");
        }
        String normalizedType = resourceType == null ? null : resourceType.trim();
        if (normalizedType != null && normalizedType.length() > MAX_RESOURCE_TYPE_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "审计资源类型过长");
        }
        String normalizedTraceId = normalizeTraceId(traceId);
        return repository.findRecent(
                projectId,
                actorId,
                normalizedType,
                normalizedTraceId,
                Math.min(normalizedLimit, MAX_QUERY_LIMIT));
    }

    /**
     * 校验管理员查询使用的 traceId，防止无界字符串进入数据库查询。
     *
     * @param traceId 原始链路标识
     * @return 规范化的小写链路标识；未提供时返回空
     */
    private String normalizeTraceId(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            return null;
        }
        String normalized = traceId.trim().toLowerCase(java.util.Locale.ROOT);
        if (!normalized.matches("[0-9a-f]{32}")) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "traceId 必须是 32 位十六进制字符串");
        }
        return normalized;
    }

    /**
     * 校验并截断必填文本。
     *
     * @param value 原始文本
     * @param maxLength 最大长度
     * @param emptyMessage 空值提示
     * @return 规范化文本
     */
    private String normalizeRequired(String value, int maxLength, String emptyMessage) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, emptyMessage);
        }
        return normalizeOptional(value, maxLength);
    }

    /**
     * 规范化可选审计文本并限制长度。
     *
     * @param value 原始文本
     * @param maxLength 最大长度
     * @return 去除首尾空白并截断的文本；空值返回 null
     */
    private String normalizeOptional(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        return normalized.length() <= maxLength
                ? normalized
                : normalized.substring(0, maxLength);
    }
}
