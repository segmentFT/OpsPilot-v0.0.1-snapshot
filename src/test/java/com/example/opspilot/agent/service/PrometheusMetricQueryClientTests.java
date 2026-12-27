package com.example.opspilot.agent.service;

import com.example.opspilot.agent.config.OperationalToolsProperties;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Prometheus 查询客户端的目录限制、结果数量和项目隔离测试。
 */
class PrometheusMetricQueryClientTests {

    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 验证别名只能解析为配置好的 PromQL，响应仅保留最近指定数量的样本。
     */
    @Test
    void runsCatalogQueryAndBoundsReturnedSamples() {
        UUID projectId = UUID.randomUUID();
        RestClient.Builder builder = RestClient.builder().baseUrl("http://localhost:9090");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/api/v1/query_range")))
                .andExpect(request -> {
                    String query = request.getURI().getRawQuery();
                    assertThat(query)
                            .contains("service%3D%22payment-prod%22")
                            .contains("limit=2")
                            .contains("step=");
                    assertThat(query).doesNotContain("sum(up)");
                })
                .andRespond(withSuccess("""
                        {
                          "status":"success",
                          "data":{"resultType":"matrix","result":[
                            {"metric":{"service":"payment-prod","instance":"host-1","password":"secret"},
                             "values":[[1796040000,"1.2"],[1796040030,"2.5"],[1796040060,"NaN"]]},
                            {"metric":{"service":"payment-prod"},"values":[[1796040000,"3.0"]]}
                          ]}
                        }
                        """, MediaType.APPLICATION_JSON));
        OperationalToolsProperties.MetricSource metric = metricSource(2, 2);
        OperationalToolsProperties properties = properties(projectId, metric);
        PrometheusMetricQueryClient client = new PrometheusMetricQueryClient(
                builder.build(), metric, properties, OpsPilotTelemetry.noOp(),
                Clock.fixed(NOW, ZoneOffset.UTC), MAPPER);

        var result = client.query(projectId, "Payment-API", "P95", 30);

        assertThat(result.path("status").asText()).isEqualTo("DATA");
        assertThat(result.path("metric").asText()).isEqualTo("p95_latency");
        assertThat(result.path("seriesCount").asInt()).isEqualTo(2);
        assertThat(result.path("sampleCount").asInt()).isEqualTo(3);
        assertThat(result.path("series").get(0).path("samples")).hasSize(2);
        assertThat(result.path("series").get(0).path("labels").has("password")).isFalse();
        server.verify();
    }

    /**
     * 验证未经配置的 PromQL 和其他项目的服务映射均不会触发 HTTP 查询。
     */
    @Test
    void rejectsRawPromQlAndCrossProjectService() {
        UUID mappedProject = UUID.randomUUID();
        UUID otherProject = UUID.randomUUID();
        RestClient.Builder builder = RestClient.builder().baseUrl("http://localhost:9090");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OperationalToolsProperties.MetricSource metric = metricSource(10, 10);
        PrometheusMetricQueryClient client = new PrometheusMetricQueryClient(
                builder.build(), metric, properties(mappedProject, metric), OpsPilotTelemetry.noOp(),
                Clock.fixed(NOW, ZoneOffset.UTC), MAPPER);

        assertThatThrownBy(() -> client.query(mappedProject, "payment-api", "sum(up)", 10))
                .isInstanceOf(OperationalToolException.class)
                .hasMessageContaining("受控查询目录");
        assertThatThrownBy(() -> client.query(otherProject, "payment-api", "p95", 10))
                .isInstanceOf(OperationalToolException.class)
                .hasMessageContaining("尚未配置");
        server.verify();
    }

    /**
     * 验证 Prometheus 错误状态不会向工具结果泄露服务端响应。
     */
    @Test
    void convertsPrometheusErrorResponseToSafeException() {
        UUID projectId = UUID.randomUUID();
        RestClient.Builder builder = RestClient.builder().baseUrl("http://localhost:9090");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/api/v1/query_range")))
                .andRespond(withSuccess("""
                        {"status":"error","error":"sensitive internal backend detail"}
                        """, MediaType.APPLICATION_JSON));
        OperationalToolsProperties.MetricSource metric = metricSource(10, 10);
        PrometheusMetricQueryClient client = new PrometheusMetricQueryClient(
                builder.build(), metric, properties(projectId, metric), OpsPilotTelemetry.noOp(),
                Clock.fixed(NOW, ZoneOffset.UTC), MAPPER);

        assertThatThrownBy(() -> client.query(projectId, "payment-api", "p95", 10))
                .isInstanceOf(OperationalToolException.class)
                .hasMessageContaining("数据源暂时不可用")
                .hasNoCause();
        server.verify();
    }

    /**
     * 构造带受控指标目录的 Prometheus 测试配置。
     */
    private OperationalToolsProperties.MetricSource metricSource(int maxSeries, int recentSamples) {
        return new OperationalToolsProperties.MetricSource(
                "prometheus",
                "http://localhost:9090",
                "",
                Duration.ofSeconds(3),
                Duration.ofSeconds(15),
                maxSeries,
                240,
                recentSamples,
                Map.of("p95_latency", "histogram_quantile(0.95, rate(request_seconds_bucket{service=\"{{service}}\"}[5m]))"),
                Map.of("p95", "p95_latency"));
    }

    /**
     * 使用固定项目映射构造完整运维配置。
     */
    private OperationalToolsProperties properties(
            UUID projectId,
            OperationalToolsProperties.MetricSource metric) {
        return new OperationalToolsProperties(
                List.of(new OperationalToolsProperties.ServiceTarget(
                        projectId, "payment-api", "payment-prod", "payment-prod")),
                OperationalToolsProperties.LogSource.localDefaults(),
                metric);
    }
}
