package com.example.opspilot.tool.service;

import com.example.opspilot.tool.domain.ToolCallLog;
import com.example.opspilot.tool.repository.ToolCallLogRepository;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 工具调用日志应用服务。
 *
 * <p>该服务统一完成参数脱敏、长度限制和状态更新，避免 Agent 或工具适配器把敏感数据直接写入数据库。</p>
 */
@Service
public class ToolCallLogService {

    private static final int MAX_SUMMARY_LENGTH = 2_000;
    private static final int MAX_ERROR_LENGTH = 1_000;

    private final ToolCallLogRepository repository;
    private final ObjectMapper objectMapper;
    private final OpsPilotTelemetry telemetry;
    private final Clock clock;

    /**
     * 创建工具调用日志服务。
     *
     * @param repository 工具调用日志仓储
     * @param objectMapper JSON 序列化器
     */
    @Autowired
    public ToolCallLogService(
            ToolCallLogRepository repository,
            ObjectMapper objectMapper,
            OpsPilotTelemetry telemetry) {
        this(repository, objectMapper, telemetry, Clock.systemUTC());
    }

    /**
     * 创建不依赖真实链路追踪器的工具调用日志服务。
     *
     * @param repository 工具日志仓储
     * @param objectMapper JSON 映射器
     */
    public ToolCallLogService(ToolCallLogRepository repository, ObjectMapper objectMapper) {
        this(repository, objectMapper, OpsPilotTelemetry.noOp(), Clock.systemUTC());
    }

    /**
     * 创建可注入时间源的工具调用日志服务。
     *
     * @param repository 工具调用日志仓储
     * @param objectMapper JSON 序列化器
     * @param clock 业务时钟
     */
    ToolCallLogService(ToolCallLogRepository repository, ObjectMapper objectMapper, Clock clock) {
        this(repository, objectMapper, OpsPilotTelemetry.noOp(), clock);
    }

    /**
     * 创建可注入时钟和链路上下文的工具调用日志服务。
     *
     * @param repository 工具日志仓储
     * @param objectMapper JSON 映射器
     * @param telemetry 当前 trace/span 标识来源
     * @param clock 业务时间来源
     */
    ToolCallLogService(
            ToolCallLogRepository repository,
            ObjectMapper objectMapper,
            OpsPilotTelemetry telemetry,
            Clock clock) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.telemetry = telemetry;
        this.clock = clock;
    }

    /**
     * 记录工具开始执行。
     *
     * @param conversationId 关联会话标识，可以为空
     * @param toolName 工具名称
     * @param arguments 工具参数
     * @return 新建日志标识
     */
    public UUID start(UUID conversationId, String toolName, Map<String, Object> arguments) {
        UUID id = UUID.randomUUID();
        OpsPilotTelemetry.TraceIdentifiers trace = telemetry.currentTraceIdentifiers();
        ToolCallLog log = new ToolCallLog(
                id,
                conversationId,
                toolName,
                summarize(arguments),
                "STARTED",
                null,
                null,
                trace.traceId(),
                trace.spanId(),
                clock.instant());
        repository.create(log);
        return id;
    }

    /**
     * 记录工具成功完成。
     *
     * @param id 日志标识
     * @param startedAt 开始时间
     */
    public void success(UUID id, Instant startedAt) {
        repository.finish(id, "SUCCEEDED", elapsedMillis(startedAt), null);
    }

    /**
     * 记录工具失败或被拒绝。
     *
     * @param id 日志标识
     * @param status 稳定状态，例如 FAILED、TIMEOUT 或 DENIED
     * @param startedAt 开始时间
     * @param errorMessage 安全错误摘要
     */
    public void failure(UUID id, String status, Instant startedAt, String errorMessage) {
        repository.finish(id, status, elapsedMillis(startedAt), normalizeError(errorMessage));
    }

    /**
     * 记录工具在权限检查阶段被拒绝。
     *
     * @param conversationId 关联会话标识，可以为空
     * @param toolName 工具名称
     * @param arguments 工具参数
     * @param errorMessage 拒绝原因摘要
     */
    public void denied(
            UUID conversationId,
            String toolName,
            Map<String, Object> arguments,
            String errorMessage) {
        Instant startedAt = clock.instant();
        UUID id = start(conversationId, toolName, arguments);
        failure(id, "DENIED", startedAt, errorMessage);
    }

    /**
     * 查询最近工具调用日志。
     *
     * @param toolName 可选工具名称
     * @param status 可选状态
     * @param limit 最大返回数量
     * @return 工具调用日志
     */
    public List<ToolCallLog> recent(String toolName, String status, Integer limit) {
        return recent(toolName, status, null, limit);
    }

    /**
     * 按工具名称、状态和 traceId 查询最近工具调用日志。
     *
     * @param toolName 可选工具名称
     * @param status 可选状态
     * @param traceId 可选 OpenTelemetry 链路标识
     * @param limit 最大返回数量
     * @return 工具调用日志
     */
    public List<ToolCallLog> recent(
            String toolName,
            String status,
            String traceId,
            Integer limit) {
        int normalizedLimit = limit == null ? 50 : Math.min(Math.max(limit, 1), 200);
        String normalizedTraceId = normalizeTraceId(traceId);
        return repository.findRecent(toolName, status, normalizedTraceId, normalizedLimit);
    }

    /**
     * 生成脱敏后的参数摘要。
     *
     * @param arguments 原始参数
     * @return 最多 2000 个字符的 JSON 摘要
     */
    private String summarize(Map<String, Object> arguments) {
        if (arguments == null || arguments.isEmpty()) {
            return "{}";
        }
        Map<String, Object> sanitized = new java.util.LinkedHashMap<>();
        arguments.forEach((key, value) -> {
            String lower = key == null ? "" : key.toLowerCase(Locale.ROOT);
            if (lower.contains("token") || lower.contains("secret")
                    || lower.contains("password") || lower.contains("api-key")) {
                sanitized.put(key, "[已脱敏]");
            } else if (value instanceof String text && text.length() > 300) {
                sanitized.put(key, text.substring(0, 300));
            } else {
                sanitized.put(key, value);
            }
        });
        try {
            String json = objectMapper.writeValueAsString(sanitized);
            return json.length() <= MAX_SUMMARY_LENGTH ? json : json.substring(0, MAX_SUMMARY_LENGTH);
        } catch (JsonProcessingException exception) {
            return "[参数摘要生成失败]";
        }
    }

    /**
     * 计算工具执行耗时。
     *
     * @param startedAt 开始时间
     * @return 非负耗时毫秒数
     */
    private long elapsedMillis(Instant startedAt) {
        return Math.max(0L, java.time.Duration.between(startedAt, clock.instant()).toMillis());
    }

    /**
     * 规范化错误摘要并限制长度。
     *
     * @param message 原始异常消息
     * @return 安全错误摘要
     */
    private String normalizeError(String message) {
        String normalized = message == null || message.isBlank() ? "工具调用失败" : message.trim();
        return normalized.length() <= MAX_ERROR_LENGTH
                ? normalized
                : normalized.substring(0, MAX_ERROR_LENGTH);
    }

    /**
     * 校验管理员查询使用的 traceId。
     *
     * @param traceId 原始链路标识
     * @return 小写的标准链路标识；未提供时返回空
     */
    private String normalizeTraceId(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            return null;
        }
        String normalized = traceId.trim().toLowerCase(Locale.ROOT);
        if (!normalized.matches("[0-9a-f]{32}")) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "traceId 必须是 32 位十六进制字符串");
        }
        return normalized;
    }
}
