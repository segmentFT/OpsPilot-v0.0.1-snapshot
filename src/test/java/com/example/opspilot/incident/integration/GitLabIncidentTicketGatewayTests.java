package com.example.opspilot.incident.integration;

import com.example.opspilot.approval.domain.ApprovalStatus;
import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.example.opspilot.incident.config.IncidentIntegrationProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * GitLab Incident 网关的创建、恢复查询和安全失败测试。
 */
class GitLabIncidentTicketGatewayTests {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");

    /**
     * 验证网关先查询来源标记，未命中后再创建 Incident，并返回有限外部引用。
     */
    @Test
    void searchesBeforeCreatingIncident() {
        UUID projectId = UUID.randomUUID();
        ApprovalTask task = task(projectId);
        String sourceKey = "opspilot-approval-" + task.id();
        RestClient.Builder builder = RestClient.builder().baseUrl("https://gitlab.example.com/api/v4");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/projects/team%2Fpayment/issues")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/projects/team%2Fpayment/issues")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(sourceKey)))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("payment-service")))
                .andRespond(withSuccess("""
                        {
                          "id": 9001,
                          "iid": 42,
                          "state": "opened",
                          "web_url": "https://gitlab.example.com/team/payment/-/issues/42"
                        }
                        """, MediaType.APPLICATION_JSON));
        GitLabIncidentTicketGateway gateway = gateway(builder, properties(projectId));

        IncidentTicketReference reference = gateway.createOrFind(task, sourceKey);

        assertThat(reference.provider()).isEqualTo("gitlab");
        assertThat(reference.externalId()).isEqualTo("9001");
        assertThat(reference.externalKey()).isEqualTo("#42");
        assertThat(reference.reused()).isFalse();
        server.verify();
    }

    /**
     * 验证重试时查询到包含完整来源标记的既有工单后不会再次发起创建请求。
     */
    @Test
    void reusesExistingIncidentAfterLostCreateResponse() {
        UUID projectId = UUID.randomUUID();
        ApprovalTask task = task(projectId);
        String sourceKey = "opspilot-approval-" + task.id();
        RestClient.Builder builder = RestClient.builder().baseUrl("https://gitlab.example.com/api/v4");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/projects/team%2Fpayment/issues")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        [{
                          "id": 9002,
                          "iid": 43,
                          "state": "opened",
                          "description": "故障记录\\nOpsPilot-Source: %s",
                          "web_url": "https://gitlab.example.com/team/payment/-/issues/43"
                        }]
                        """.formatted(sourceKey), MediaType.APPLICATION_JSON));
        GitLabIncidentTicketGateway gateway = gateway(builder, properties(projectId));

        IncidentTicketReference reference = gateway.createOrFind(task, sourceKey);

        assertThat(reference.externalKey()).isEqualTo("#43");
        assertThat(reference.reused()).isTrue();
        server.verify();
    }

    /**
     * 验证下游失败不会把 GitLab 原始响应正文暴露到审批失败信息。
     */
    @Test
    void convertsGitLabFailureToSafeException() {
        UUID projectId = UUID.randomUUID();
        ApprovalTask task = task(projectId);
        RestClient.Builder builder = RestClient.builder().baseUrl("https://gitlab.example.com/api/v4");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/projects/team%2Fpayment/issues")))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"message\":\"secret backend detail\"}"));
        GitLabIncidentTicketGateway gateway = gateway(builder, properties(projectId));

        assertThatThrownBy(() -> gateway.createOrFind(task, "opspilot-approval-" + task.id()))
                .isInstanceOf(IncidentDeliveryException.class)
                .hasMessageContaining("查询失败")
                .hasMessageNotContaining("secret backend detail");
        server.verify();
    }

    /**
     * 构造测试用 GitLab 网关并绑定模拟 HTTP 服务器使用的 RestClient。
     */
    private GitLabIncidentTicketGateway gateway(
            RestClient.Builder builder,
            IncidentIntegrationProperties.GitLab properties) {
        return new GitLabIncidentTicketGateway(
                builder.build(),
                properties,
                MAPPER,
                OpsPilotTelemetry.noOp(),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /**
     * 构造只允许当前项目写入 GitLab 命名空间项目 team/payment 的配置，并验证斜线会被安全编码。
     */
    private IncidentIntegrationProperties.GitLab properties(UUID projectId) {
        return new IncidentIntegrationProperties.GitLab(
                "https://gitlab.example.com/api/v4",
                "test-token",
                Duration.ofSeconds(3),
                true,
                "incident",
                "high",
                List.of("opspilot", "production"),
                List.of(new IncidentIntegrationProperties.ProjectMapping(projectId, "team/payment")));
    }

    /**
     * 构造包含不可变故障工单参数的已批准任务。
     */
    private ApprovalTask task(UUID projectId) {
        UUID taskId = UUID.randomUUID();
        ObjectNode arguments = MAPPER.createObjectNode()
                .put("title", "支付服务持续返回 502")
                .put("summary", "生产环境错误率超过阈值，需要跟踪处置")
                .put("service", "payment-service");
        return new ApprovalTask(
                taskId,
                projectId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "incident.create",
                "创建支付故障工单",
                arguments,
                "request-hash",
                "contract-hash",
                "incident-" + taskId,
                ApprovalStatus.APPROVED,
                NOW.plus(Duration.ofMinutes(30)),
                UUID.randomUUID(),
                "同意创建",
                NOW,
                null,
                0,
                null,
                null,
                null,
                NOW,
                NOW);
    }
}
