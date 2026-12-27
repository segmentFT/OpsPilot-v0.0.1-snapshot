package com.example.opspilot.agent.service;

import com.example.opspilot.agent.config.OperationalToolsProperties;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.micrometer.observation.Observation;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Loki 日志查询 HTTP 客户端。
 *
 * <p>客户端只构造固定的 Loki {@code query_range} 请求：服务标签来自项目服务映射，关键词经过
 * LogQL 字符串转义，时间范围和结果数量受到配置限制。它不接受模型传来的完整 LogQL 表达式。</p>
 */
public class LokiLogSearchClient {

    /**
     * 匹配常见的凭据字段写法，包括普通键值、Authorization Bearer/Basic 和 JSON 字符串。
     *
     * <p>字段名前使用负向边界，避免把 {@code tokenCount} 等普通业务字段误判为令牌；值部分
     * 优先整体匹配带引号字符串和认证方案，防止只替换 {@code Bearer} 而留下真实令牌。</p>
     */
    private static final Pattern SECRET_FIELD = Pattern.compile(
            "(?i)((?<![A-Za-z0-9_])[\\\"']?(?:authorization|password|passwd|token|secret|api[_-]?key)"
                    + "[\\\"']?\\s*[:=]\\s*)"
                    + "(?:(?:bearer|basic)\\s+[^\\s,;]+|[\\\"'][^\\\"']*[\\\"']|[^\\s,;]+)");

    private final RestClient restClient;
    private final OperationalToolsProperties.LogSource properties;
    private final OperationalToolsProperties toolsProperties;
    private final OpsPilotTelemetry telemetry;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    /**
     * 创建 Loki 查询客户端。
     *
     * @param restClient 带有基础地址、超时和认证头的专用 HTTP 客户端
     * @param properties Loki 超时、结果条数和文本长度配置
     * @param toolsProperties 项目与外部服务名的受控映射
     * @param telemetry 数据源调用指标和链路记录器
     * @param clock 可替换的业务时间源
     * @param objectMapper JSON 结果解析和安全对象构造器
     */
    public LokiLogSearchClient(
            RestClient restClient,
            OperationalToolsProperties.LogSource properties,
            OperationalToolsProperties toolsProperties,
            OpsPilotTelemetry telemetry,
            Clock clock,
            ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.properties = properties;
        this.toolsProperties = toolsProperties;
        this.telemetry = telemetry;
        this.clock = clock;
        this.objectMapper = objectMapper;
    }

    /**
     * 按项目权限范围查询指定服务最近一段时间内匹配关键词的日志。
     *
     * @param projectId 当前工具调用归属项目
     * @param service 模型请求的服务别名
     * @param keyword 限定长度和字符范围的关键词
     * @param requestedMinutes 用户请求的时间窗口；空值默认 60 分钟
     * @return 只包含已裁剪、脱敏日志内容和查询元数据的结构化结果
     * @throws OperationalToolException 服务未映射、Loki 不可用或请求超时时抛出安全异常
     * @throws IllegalArgumentException 工具参数不满足客户端防御性边界时抛出
     */
    public JsonNode search(UUID projectId, String service, String keyword, Integer requestedMinutes) {
        String safeService = normalizeService(service);
        String safeKeyword = normalizeKeyword(keyword);
        int minutes = normalizeMinutes(requestedMinutes);
        OperationalToolsProperties.ServiceTarget target = findTarget(projectId, safeService);
        if (target == null || target.logLabelValue().isBlank()) {
            telemetry.recordOperationalDataSource("loki", "unmapped_service", 0L);
            throw OperationalToolException.serviceNotMapped();
        }

        Instant end = clock.instant();
        Instant start = end.minusSeconds(minutes * 60L);
        long startedNanos = System.nanoTime();
        String outcome = "failed";
        Throwable failure = null;
        Observation observation = telemetry.startObservation(
                "opspilot.operational.source",
                "operational source loki",
                Map.of("source", "loki"),
                Map.of("project.id", projectId.toString(), "service.name", safeService));
        try (Observation.Scope ignored = observation.openScope()) {
            String query = "{" + properties.serviceLabel() + "=\""
                    + escapeLogqlString(target.logLabelValue()) + "\"} |= \""
                    + escapeLogqlString(safeKeyword) + "\"";
            JsonNode response = restClient.get()
                    .uri("/loki/api/v1/query_range"
                                    + "?query={query}&start={start}&end={end}&limit={limit}&direction={direction}",
                            Map.of(
                                    "query", query,
                                    "start", toNanos(start),
                                    "end", toNanos(end),
                                    "limit", properties.maxEntries(),
                                    "direction", "backward"))
                    .headers(headers -> {
                        if (!toolsProperties.log().tenantId().isBlank()) {
                            headers.set("X-Scope-OrgID", toolsProperties.log().tenantId());
                        }
                    })
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (request, responseBody) -> {
                        throw OperationalToolException.sourceUnavailable();
                    })
                    .body(JsonNode.class);
            JsonNode result = toSafeResult(response, safeService, safeKeyword, start, end, minutes);
            outcome = result.path("status").asText().equals("NO_DATA") ? "empty" : "success";
            return result;
        } catch (ResourceAccessException exception) {
            failure = exception;
            if (hasTimeoutCause(exception)) {
                outcome = "timeout";
                throw OperationalToolException.sourceTimeout();
            }
            outcome = "unavailable";
            throw OperationalToolException.sourceUnavailable();
        } catch (OperationalToolException exception) {
            failure = exception;
            outcome = "unavailable";
            throw exception;
        } catch (RestClientException | IllegalStateException exception) {
            failure = exception;
            outcome = "unavailable";
            throw OperationalToolException.sourceUnavailable();
        } finally {
            telemetry.recordOperationalDataSource("loki", outcome, System.nanoTime() - startedNanos);
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 将 Loki 响应压缩为模型可安全使用的有限日志摘要。
     */
    private JsonNode toSafeResult(
            JsonNode response,
            String service,
            String keyword,
            Instant start,
            Instant end,
            int minutes) {
        if (response == null || !"success".equals(response.path("status").asText())) {
            throw OperationalToolException.sourceUnavailable();
        }
        List<LogEntry> entries = new ArrayList<>();
        JsonNode streams = response.path("data").path("result");
        if (!streams.isArray()) {
            throw OperationalToolException.sourceUnavailable();
        }
        for (JsonNode stream : streams) {
            JsonNode values = stream.path("values");
            if (!values.isArray()) {
                continue;
            }
            for (JsonNode value : values) {
                if (value.isArray() && value.size() >= 2 && value.get(0).isTextual()) {
                    String timestamp = normalizeLokiTimestamp(value.get(0).asText());
                    String message = redactAndTruncate(value.get(1).asText());
                    entries.add(new LogEntry(timestamp, message));
                }
            }
        }
        entries.sort(Comparator.comparing(LogEntry::timestamp).reversed());
        ArrayNode logs = objectMapper.createArrayNode();
        entries.stream().limit(properties.maxEntries()).forEach(entry -> logs.add(
                objectMapper.createObjectNode()
                        .put("timestamp", entry.timestamp())
                        .put("message", entry.message())));
        ObjectNode result = objectMapper.createObjectNode()
                .put("ok", true)
                .put("status", entries.isEmpty() ? "NO_DATA" : "DATA")
                .put("source", "loki")
                .put("service", service)
                .put("keyword", keyword)
                .put("windowMinutes", minutes)
                .put("start", start.toString())
                .put("end", end.toString())
                .put("count", Math.min(entries.size(), properties.maxEntries()))
                .set("logs", logs);
        if (entries.isEmpty()) {
            result.put("message", "Loki 查询成功，但指定时间范围内没有匹配日志；这不代表服务没有其他故障");
        }
        return result;
    }

    /**
     * 从项目配置中查找服务映射，禁止跨项目复用同名服务的外部标签。
     */
    private OperationalToolsProperties.ServiceTarget findTarget(UUID projectId, String service) {
        if (projectId == null || toolsProperties == null) {
            return null;
        }
        return toolsProperties.serviceTargets().stream()
                .filter(target -> target.projectId().equals(projectId))
                .filter(target -> OperationalToolsProperties.normalizeService(target.service()).equals(service))
                .findFirst()
                .orElse(null);
    }

    /**
     * 校验并规范化服务名称。
     */
    private String normalizeService(String service) {
        String normalized = OperationalToolsProperties.normalizeService(service);
        if (normalized.isBlank() || normalized.length() > 100) {
            throw new IllegalArgumentException("服务名称长度必须位于 1 到 100 之间");
        }
        return normalized;
    }

    /**
     * 校验关键词，拒绝控制字符并限制单次查询范围。
     */
    private String normalizeKeyword(String keyword) {
        String normalized = keyword == null ? "" : keyword.trim();
        if (normalized.isBlank() || normalized.length() > 200
                || normalized.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("日志关键词必须为 1 到 200 个可打印字符");
        }
        return normalized;
    }

    /**
     * 将请求时间窗口限制在工具契约允许的 1 到 1440 分钟之间。
     */
    private int normalizeMinutes(Integer minutes) {
        int value = minutes == null ? 60 : minutes;
        if (value < 1 || value > 1_440) {
            throw new IllegalArgumentException("日志查询时间范围必须位于 1 到 1440 分钟之间");
        }
        return value;
    }

    /**
     * 对 LogQL 双引号字符串中的反斜线、引号和换行进行转义。
     */
    private String escapeLogqlString(String value) {
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "\\r")
                .replace("\n", "\\n");
    }

    /**
     * 把 Loki 所需时间编码为 Unix 纳秒字符串。
     */
    private String toNanos(Instant instant) {
        return java.math.BigInteger.valueOf(instant.getEpochSecond())
                .multiply(java.math.BigInteger.valueOf(1_000_000_000L))
                .add(java.math.BigInteger.valueOf(instant.getNano()))
                .toString();
    }

    /**
     * 将 Loki 返回的 Unix 纳秒时间转换为 ISO-8601；异常值使用明确占位符而非中断整个结果。
     */
    private String normalizeLokiTimestamp(String value) {
        try {
            java.math.BigInteger nanos = new java.math.BigInteger(value);
            java.math.BigInteger[] parts = nanos.divideAndRemainder(
                    java.math.BigInteger.valueOf(1_000_000_000L));
            return Instant.ofEpochSecond(parts[0].longValueExact(), parts[1].longValueExact()).toString();
        } catch (RuntimeException exception) {
            return "UNKNOWN_TIMESTAMP";
        }
    }

    /**
     * 截断并脱敏日志正文中的常见凭据字段。
     */
    private String redactAndTruncate(String rawMessage) {
        String normalized = rawMessage == null ? "" : rawMessage.replaceAll("[\\r\\n\\t]+", " ").trim();
        normalized = SECRET_FIELD.matcher(normalized).replaceAll("$1[已脱敏]");
        if (normalized.length() > properties.maxMessageCharacters()) {
            normalized = normalized.substring(0, properties.maxMessageCharacters()) + "…[已截断]";
        }
        return normalized;
    }

    /**
     * 判断资源访问异常链中是否存在连接或读取超时。
     */
    private boolean hasTimeoutCause(Throwable exception) {
        for (Throwable current = exception; current != null; current = current.getCause()) {
            if (current instanceof java.net.SocketTimeoutException
                    || current instanceof java.util.concurrent.TimeoutException) {
                return true;
            }
        }
        return false;
    }

    /**
     * 表示已经裁剪和脱敏的单条 Loki 日志。
     */
    private record LogEntry(String timestamp, String message) {
    }
}
