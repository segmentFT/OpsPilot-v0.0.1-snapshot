package com.example.opspilot.agent.service;

import com.example.opspilot.agent.config.OperationalToolsProperties;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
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
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/**
 * Loki 查询客户端的请求边界、结果裁剪和脱敏测试。
 */
class LokiLogSearchClientTests {

    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 验证真实查询只使用配置映射，且返回日志已脱敏、截断并限制条数。
     */
    @Test
    void searchesMappedServiceAndReturnsRedactedBoundedLogs() {
        UUID projectId = UUID.randomUUID();
        RestClient.Builder builder = RestClient.builder().baseUrl("http://localhost:3100");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/loki/api/v1/query_range")))
                .andExpect(request -> {
                    String query = request.getURI().getRawQuery();
                    assertThat(query)
                            .contains("service%3D%22payment-prod%22")
                            .contains("%7C%3D%20%22502%22")
                            .contains("limit=1");
                })
                .andRespond(withSuccess("""
                        {
                          "status":"success",
                          "data":{"resultType":"streams","result":[
                            {"stream":{"service":"payment-prod"},"values":[
                              ["1796040000000000000","HTTP 502 token=super-secret request failed"],
                              ["1796040001000000000","Authorization: Bearer bearer-secret {\\\"api_key\\\":\\\"json-secret\\\"} connection timeout"]
                            ]}
                          ]}
                        }
                        """, MediaType.APPLICATION_JSON));
        OperationalToolsProperties.LogSource log = new OperationalToolsProperties.LogSource(
                "loki", "http://localhost:3100", "", "", "service",
                Duration.ofSeconds(3), 1, 100);
        OperationalToolsProperties properties = properties(projectId, log);
        LokiLogSearchClient client = new LokiLogSearchClient(
                builder.build(), log, properties, OpsPilotTelemetry.noOp(),
                Clock.fixed(NOW, ZoneOffset.UTC), MAPPER);

        var result = client.search(projectId, "Payment-API", "502", 30);

        assertThat(result.path("status").asText()).isEqualTo("DATA");
        assertThat(result.path("count").asInt()).isEqualTo(1);
        assertThat(result.path("logs").get(0).path("message").asText())
                .contains("[已脱敏]")
                .doesNotContain("super-secret", "bearer-secret", "json-secret", "Bearer");
        assertThat(result.path("logs").get(0).path("message").asText().length()).isLessThanOrEqualTo(110);
        server.verify();
    }

    /**
     * 验证同名服务不能通过其他项目的服务映射查询日志。
     */
    @Test
    void rejectsServiceMappedOnlyInAnotherProjectBeforeHttpRequest() {
        UUID mappedProject = UUID.randomUUID();
        UUID requestedProject = UUID.randomUUID();
        RestClient.Builder builder = RestClient.builder().baseUrl("http://localhost:3100");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OperationalToolsProperties.LogSource log = new OperationalToolsProperties.LogSource(
                "loki", "http://localhost:3100", "", "", "service",
                Duration.ofSeconds(3), 20, 500);
        LokiLogSearchClient client = new LokiLogSearchClient(
                builder.build(), log, properties(mappedProject, log), OpsPilotTelemetry.noOp(),
                Clock.fixed(NOW, ZoneOffset.UTC), MAPPER);

        assertThatThrownBy(() -> client.search(requestedProject, "payment-api", "502", 10))
                .isInstanceOf(OperationalToolException.class)
                .hasMessageContaining("尚未配置");
        server.verify();
    }

    /**
     * 验证服务端返回失败时只向上层暴露稳定摘要，不传递响应正文。
     */
    @Test
    void convertsUpstreamFailureToSafeException() {
        UUID projectId = UUID.randomUUID();
        RestClient.Builder builder = RestClient.builder().baseUrl("http://localhost:3100");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/loki/api/v1/query_range")))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"status\":\"error\",\"error\":\"sensitive backend detail\"}"));
        OperationalToolsProperties.LogSource log = new OperationalToolsProperties.LogSource(
                "loki", "http://localhost:3100", "", "", "service",
                Duration.ofSeconds(3), 20, 500);
        LokiLogSearchClient client = new LokiLogSearchClient(
                builder.build(), log, properties(projectId, log), OpsPilotTelemetry.noOp(),
                Clock.fixed(NOW, ZoneOffset.UTC), MAPPER);

        assertThatThrownBy(() -> client.search(projectId, "payment-api", "502", 10))
                .isInstanceOf(OperationalToolException.class)
                .hasMessageContaining("数据源暂时不可用")
                .hasNoCause();
        server.verify();
    }

    /**
     * 使用固定项目服务映射构造测试用完整运维属性。
     */
    private OperationalToolsProperties properties(
            UUID projectId,
            OperationalToolsProperties.LogSource log) {
        return new OperationalToolsProperties(
                List.of(new OperationalToolsProperties.ServiceTarget(
                        projectId, "payment-api", "payment-prod", "payment-prod")),
                log,
                OperationalToolsProperties.MetricSource.localDefaults());
    }
}
