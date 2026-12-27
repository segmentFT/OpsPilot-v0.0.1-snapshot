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

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Prometheus 区间查询 HTTP 客户端。
 *
 * <p>模型只能选择配置目录中的指标名或别名。实际 PromQL 模板由应用配置维护，服务标签值来自
 * 项目服务映射，查询时间步长、时序条数和返回样本数均在应用侧限制。</p>
 */
public class PrometheusMetricQueryClient {

    private final RestClient restClient;
    private final OperationalToolsProperties.MetricSource properties;
    private final OperationalToolsProperties toolsProperties;
    private final OpsPilotTelemetry telemetry;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    /**
     * 创建 Prometheus 区间查询客户端。
     *
     * @param restClient 带超时和认证头的 Prometheus HTTP 客户端
     * @param properties 指标目录、查询步长和结果上限配置
     * @param toolsProperties 项目服务目标映射
     * @param telemetry 指标和链路记录器
     * @param clock 可替换时间源
     * @param objectMapper JSON 解析器和安全结果构造器
     */
    public PrometheusMetricQueryClient(
            RestClient restClient,
            OperationalToolsProperties.MetricSource properties,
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
     * 查询受控指标目录中某服务最近一段时间的数据。
     *
     * @param projectId 当前工具调用归属项目
     * @param service 模型请求的服务别名
     * @param requestedMetric 受控指标名或配置别名
     * @param requestedMinutes 查询时间范围，空值默认 60 分钟
     * @return 限制了时序和样本数量的结构化监控结果
     * @throws OperationalToolException 服务未映射、指标未获准、Prometheus 不可用或超时时抛出
     * @throws IllegalArgumentException 工具参数不满足防御性边界时抛出
     */
    public JsonNode query(UUID projectId, String service, String requestedMetric, Integer requestedMinutes) {
        String safeService = normalizeService(service);
        int minutes = normalizeMinutes(requestedMinutes);
        String metricName = properties.resolveMetricName(requestedMetric);
        if (metricName.isBlank()) {
            telemetry.recordOperationalDataSource("prometheus", "metric_not_allowed", 0L);
            throw OperationalToolException.metricNotAllowed();
        }
        OperationalToolsProperties.ServiceTarget target = findTarget(projectId, safeService);
        if (target == null || target.metricLabelValue().isBlank()) {
            telemetry.recordOperationalDataSource("prometheus", "unmapped_service", 0L);
            throw OperationalToolException.serviceNotMapped();
        }

        Instant end = clock.instant();
        Instant start = end.minusSeconds(minutes * 60L);
        long startedNanos = System.nanoTime();
        String outcome = "failed";
        Throwable failure = null;
        Observation observation = telemetry.startObservation(
                "opspilot.operational.source",
                "operational source prometheus",
                Map.of("source", "prometheus"),
                Map.of("project.id", projectId.toString(), "service.name", safeService));
        try (Observation.Scope ignored = observation.openScope()) {
            String query = properties.queries().get(metricName)
                    .replace("{{service}}", escapePrometheusLabel(target.metricLabelValue()));
            String step = queryStep(start, end);
            JsonNode response = restClient.get()
                    .uri("/api/v1/query_range"
                                    + "?query={query}&start={start}&end={end}&step={step}&limit={limit}",
                            Map.of(
                                    "query", query,
                                    "start", start.toString(),
                                    "end", end.toString(),
                                    "step", step,
                                    "limit", properties.maxSeries()))
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (request, responseBody) -> {
                        throw OperationalToolException.sourceUnavailable();
                    })
                    .body(JsonNode.class);
            JsonNode result = toSafeResult(response, safeService, metricName, start, end, minutes, step);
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
            telemetry.recordOperationalDataSource("prometheus", outcome, System.nanoTime() - startedNanos);
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 将 Prometheus 矩阵响应压缩为受限时序与最近样本。
     */
    private JsonNode toSafeResult(
            JsonNode response,
            String service,
            String metric,
            Instant start,
            Instant end,
            int minutes,
            String step) {
        if (response == null || !"success".equals(response.path("status").asText())
                || !"matrix".equals(response.path("data").path("resultType").asText())) {
            throw OperationalToolException.sourceUnavailable();
        }
        JsonNode series = response.path("data").path("result");
        if (!series.isArray()) {
            throw OperationalToolException.sourceUnavailable();
        }
        ArrayNode outputSeries = objectMapper.createArrayNode();
        int seriesCount = 0;
        int sampleCount = 0;
        for (JsonNode item : series) {
            if (seriesCount >= properties.maxSeries()) {
                break;
            }
            JsonNode values = item.path("values");
            if (!values.isArray()) {
                continue;
            }
            List<JsonNode> recent = new ArrayList<>();
            for (JsonNode value : values) {
                if (value.isArray() && value.size() >= 2 && value.get(0).isNumber()
                        && isFiniteNumber(value.get(1).asText())) {
                    recent.add(value);
                }
            }
            int fromIndex = Math.max(0, recent.size() - properties.recentSamples());
            ArrayNode samples = objectMapper.createArrayNode();
            for (JsonNode value : recent.subList(fromIndex, recent.size())) {
                double epochSeconds = value.get(0).asDouble();
                String metricValue = value.get(1).asText();
                ObjectNode sample = objectMapper.createObjectNode()
                        .put("timestamp", Instant.ofEpochMilli((long) (epochSeconds * 1_000D)).toString())
                        .put("value", new BigDecimal(metricValue));
                samples.add(sample);
            }
            if (samples.isEmpty()) {
                continue;
            }
            ObjectNode outputItem = objectMapper.createObjectNode();
            outputItem.set("labels", safeLabels(item.path("metric")));
            outputItem.set("samples", samples);
            outputSeries.add(outputItem);
            seriesCount++;
            sampleCount += samples.size();
        }
        ObjectNode result = objectMapper.createObjectNode()
                .put("ok", true)
                .put("status", seriesCount == 0 ? "NO_DATA" : "DATA")
                .put("source", "prometheus")
                .put("service", service)
                .put("metric", metric)
                .put("windowMinutes", minutes)
                .put("start", start.toString())
                .put("end", end.toString())
                .put("step", step)
                .put("seriesCount", seriesCount)
                .put("sampleCount", sampleCount)
                .set("series", outputSeries);
        if (seriesCount == 0) {
            result.put("message", "Prometheus 查询成功，但指定时间范围内没有该指标数据；这不代表服务没有其他故障");
        }
        return result;
    }

    /**
     * 只保留值有限、长度受控的 Prometheus 标签，避免把完整标签集传回模型。
     */
    private ObjectNode safeLabels(JsonNode labels) {
        ObjectNode safe = objectMapper.createObjectNode();
        if (!labels.isObject()) {
            return safe;
        }
        var fields = labels.fields();
        while (fields.hasNext() && safe.size() < 12) {
            Map.Entry<String, JsonNode> field = fields.next();
            String name = field.getKey();
            String lowerName = name.toLowerCase(java.util.Locale.ROOT);
            boolean sensitive = lowerName.contains("password") || lowerName.contains("secret")
                    || lowerName.contains("token") || lowerName.contains("authorization")
                    || lowerName.contains("api_key") || lowerName.contains("apikey");
            if (!sensitive && name.matches("[a-zA-Z_][a-zA-Z0-9_]{0,99}")
                    && field.getValue().isTextual()) {
                String value = field.getValue().asText();
                safe.put(name, value.length() <= 200 ? value : value.substring(0, 200));
            }
        }
        return safe;
    }

    /**
     * 限制样本值为有限十进制数字，过滤 NaN、Infinity 和异常长字符串。
     */
    private boolean isFiniteNumber(String value) {
        if (value == null || value.length() > 80) {
            return false;
        }
        try {
            new BigDecimal(value);
            return true;
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    /**
     * 根据查询时间跨度和样本预算生成有限的 Prometheus 步长。
     */
    private String queryStep(Instant start, Instant end) {
        long seconds = Math.max(1L, Duration.between(start, end).toSeconds());
        long budgetStepSeconds = (seconds + properties.maxSamplesPerSeries() - 1L)
                / properties.maxSamplesPerSeries();
        long minimumSeconds = Math.max(1L, properties.minStep().toSeconds());
        long stepSeconds = Math.max(minimumSeconds, budgetStepSeconds);
        return stepSeconds + "s";
    }

    /**
     * 对 PromQL 双引号标签值进行转义，不改变服务映射实际含义。
     */
    private String escapePrometheusLabel(String value) {
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }

    /**
     * 按项目标识和规范化服务别名匹配允许查询的外部目标。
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
     * 校验服务名长度。
     */
    private String normalizeService(String service) {
        String normalized = OperationalToolsProperties.normalizeService(service);
        if (normalized.isBlank() || normalized.length() > 100) {
            throw new IllegalArgumentException("服务名称长度必须位于 1 到 100 之间");
        }
        return normalized;
    }

    /**
     * 限制查询窗口在一到 1440 分钟之间。
     */
    private int normalizeMinutes(Integer minutes) {
        int value = minutes == null ? 60 : minutes;
        if (value < 1 || value > 1_440) {
            throw new IllegalArgumentException("监控查询时间范围必须位于 1 到 1440 分钟之间");
        }
        return value;
    }

    /**
     * 判断外部连接异常是否由网络或读取超时造成。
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
}
