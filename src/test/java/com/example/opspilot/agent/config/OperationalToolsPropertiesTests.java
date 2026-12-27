package com.example.opspilot.agent.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证运维数据源配置在应用启动时完成关键安全边界检查。
 */
class OperationalToolsPropertiesTests {

    /**
     * 验证服务映射按项目隔离，并将别名解析限定在服务端指标目录。
     */
    @Test
    void resolvesConfiguredMetricAliasesAndProjectScopedTargets() {
        UUID projectId = UUID.randomUUID();
        OperationalToolsProperties.MetricSource metric = new OperationalToolsProperties.MetricSource(
                "prometheus",
                "http://localhost:9090",
                "",
                Duration.ofSeconds(3),
                Duration.ofSeconds(15),
                10,
                240,
                10,
                Map.of("p95_latency", "histogram_quantile(0.95, rate(x{service=\"{{service}}\"}[5m]))"),
                Map.of("p95", "p95_latency"));
        OperationalToolsProperties properties = new OperationalToolsProperties(
                List.of(new OperationalToolsProperties.ServiceTarget(
                        projectId, "payment-api", "payment-log", "payment-metrics")),
                OperationalToolsProperties.LogSource.localDefaults(),
                metric);

        assertThat(metric.resolveMetricName("P95")).isEqualTo("p95_latency");
        assertThat(metric.resolveMetricName("sum(up)")).isEmpty();
        assertThat(properties.serviceTargets()).singleElement()
                .extracting(OperationalToolsProperties.ServiceTarget::projectId)
                .isEqualTo(projectId);
    }

    /**
     * 验证缺少服务标签占位符的查询模板不能被启用。
     */
    @Test
    void rejectsPrometheusQueryWithoutServiceScope() {
        assertThatThrownBy(() -> new OperationalToolsProperties.MetricSource(
                "prometheus",
                "http://localhost:9090",
                "",
                Duration.ofSeconds(3),
                Duration.ofSeconds(15),
                10,
                240,
                10,
                Map.of("global_up", "sum(up)"),
                Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("服务占位符");
    }

    /**
     * 验证同一项目内服务映射不能重复，也不能使用带凭据的外部 URL。
     */
    @Test
    void rejectsAmbiguousMappingsAndCredentialsEmbeddedInUrl() {
        UUID projectId = UUID.randomUUID();
        var duplicateTargets = List.of(
                new OperationalToolsProperties.ServiceTarget(projectId, "payment", "payment", "payment"),
                new OperationalToolsProperties.ServiceTarget(projectId, "PAYMENT", "payment-2", "payment-2"));
        assertThatThrownBy(() -> new OperationalToolsProperties(
                duplicateTargets,
                OperationalToolsProperties.LogSource.localDefaults(),
                OperationalToolsProperties.MetricSource.localDefaults()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("重复");

        assertThatThrownBy(() -> new OperationalToolsProperties.LogSource(
                "loki",
                "http://user:password@localhost:3100",
                "",
                "",
                "service",
                Duration.ofSeconds(3),
                20,
                500))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HTTP/HTTPS");
    }

    /**
     * 验证外部数据源令牌不能包含换行等控制字符，避免请求头注入和配置误解析。
     */
    @Test
    void rejectsControlCharactersInOperationalBearerTokens() {
        assertThatThrownBy(() -> new OperationalToolsProperties.LogSource(
                "loki",
                "http://localhost:3100",
                "valid-prefix\r\nInjected: value",
                "",
                "service",
                Duration.ofSeconds(3),
                20,
                500))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Bearer Token");

        assertThatThrownBy(() -> new OperationalToolsProperties.MetricSource(
                "prometheus",
                "http://localhost:9090",
                "valid-prefix\nInjected: value",
                Duration.ofSeconds(3),
                Duration.ofSeconds(15),
                10,
                240,
                10,
                Map.of("p95_latency", "rate(x{service=\"{{service}}\"}[5m])"),
                Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Bearer Token");
    }
}
