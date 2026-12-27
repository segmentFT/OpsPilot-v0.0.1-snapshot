package com.example.opspilot.incident.integration;

import com.example.opspilot.approval.domain.ApprovalStatus;
import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.example.opspilot.incident.config.IncidentIntegrationProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MCP 工单网关的服务器契约、幂等查询、创建参数和安全失败测试。
 */
class McpIncidentTicketGatewayTests {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");

    /**
     * 验证查询工具命中既有工单后直接返回原引用，不调用创建工具。
     */
    @Test
    void reusesExistingTicketReturnedByFindTool() {
        UUID projectId = UUID.randomUUID();
        McpSyncClient client = preparedClient();
        when(client.callTool(any())).thenReturn(result("""
                {
                  "found": true,
                  "ticket": {
                    "id": "9002",
                    "key": "INC-43",
                    "status": "open",
                    "url": "https://tickets.example.com/incidents/43"
                  }
                }
                """));
        McpIncidentTicketGateway gateway = gateway(client, projectId);

        IncidentTicketReference reference = gateway.createOrFind(
                task(projectId), "opspilot-approval-source");

        assertThat(reference.provider()).isEqualTo("mcp");
        assertThat(reference.externalKey()).isEqualTo("INC-43");
        assertThat(reference.status()).isEqualTo("OPEN");
        assertThat(reference.reused()).isTrue();
        verify(client, times(1)).callTool(any());
    }

    /**
     * 验证查询未命中后使用配置项目和审批固化参数调用创建工具。
     */
    @Test
    void createsTicketWithMappedProjectAndApprovedArguments() {
        UUID projectId = UUID.randomUUID();
        McpSyncClient client = preparedClient();
        when(client.callTool(any()))
                .thenReturn(result("{\"found\":false}"))
                .thenReturn(result("""
                        {
                          "ticket": {
                            "id": "9003",
                            "key": "INC-44",
                            "status": "opened",
                            "url": "https://tickets.example.com/incidents/44"
                          }
                        }
                        """));
        McpIncidentTicketGateway gateway = gateway(client, projectId);

        IncidentTicketReference reference = gateway.createOrFind(
                task(projectId), "opspilot-approval-source");

        ArgumentCaptor<McpSchema.CallToolRequest> captor =
                ArgumentCaptor.forClass(McpSchema.CallToolRequest.class);
        verify(client, times(2)).callTool(captor.capture());
        List<McpSchema.CallToolRequest> calls = captor.getAllValues();
        assertThat(calls.get(0).name()).isEqualTo("incident_find_by_source");
        assertThat(calls.get(0).arguments()).containsEntry("project", "team/payment");
        assertThat(calls.get(1).name()).isEqualTo("incident_create");
        assertThat(calls.get(1).arguments())
                .containsEntry("project", "team/payment")
                .containsEntry("service", "payment-service")
                .containsEntry("sourceKey", "opspilot-approval-source");
        assertThat(reference.externalId()).isEqualTo("9003");
        assertThat(reference.reused()).isFalse();
    }

    /**
     * 验证 MCP 错误内容不会进入可以返回给审批调用方的异常消息。
     */
    @Test
    void hidesRawMcpErrorContent() {
        UUID projectId = UUID.randomUUID();
        McpSyncClient client = preparedClient();
        when(client.callTool(any())).thenReturn(new McpSchema.CallToolResult(
                List.of(new McpSchema.TextContent("secret downstream detail")),
                true));
        McpIncidentTicketGateway gateway = gateway(client, projectId);

        assertThatThrownBy(() -> gateway.createOrFind(
                task(projectId), "opspilot-approval-source"))
                .isInstanceOf(IncidentDeliveryException.class)
                .hasMessageContaining("工具执行失败")
                .hasMessageNotContaining("secret downstream detail");
    }

    /**
     * 验证服务器身份不匹配时网关在启动阶段拒绝建立交付边界。
     */
    @Test
    void rejectsUnexpectedMcpServerIdentity() {
        UUID projectId = UUID.randomUUID();
        McpSyncClient client = mock(McpSyncClient.class);
        when(client.isInitialized()).thenReturn(true);
        when(client.getServerInfo()).thenReturn(new McpSchema.Implementation("unknown-server", "1.0"));

        assertThatThrownBy(() -> gateway(client, projectId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("名称与配置不匹配");
        verify(client, never()).listTools();
    }

    /**
     * 构造已经初始化且声明两个必需工具的 MCP 客户端替身。
     */
    private McpSyncClient preparedClient() {
        McpSyncClient client = mock(McpSyncClient.class);
        when(client.isInitialized()).thenReturn(true);
        when(client.getServerInfo()).thenReturn(
                new McpSchema.Implementation("incident-mcp-server", "1.0"));
        when(client.listTools()).thenReturn(new McpSchema.ListToolsResult(
                List.of(
                        new McpSchema.Tool("incident_find_by_source", "按来源键查询", "{}"),
                        new McpSchema.Tool("incident_create", "创建工单", "{}")),
                null));
        return client;
    }

    /**
     * 使用固定项目映射和时钟创建待测网关。
     */
    private McpIncidentTicketGateway gateway(McpSyncClient client, UUID projectId) {
        IncidentIntegrationProperties.Mcp properties = new IncidentIntegrationProperties.Mcp(
                "http://localhost:8090",
                "/sse",
                "test-token",
                Duration.ofSeconds(5),
                "incident-mcp-server",
                "incident_find_by_source",
                "incident_create",
                32_768,
                List.of(new IncidentIntegrationProperties.ProjectMapping(
                        projectId, "team/payment")));
        return new McpIncidentTicketGateway(
                client,
                properties,
                MAPPER,
                OpsPilotTelemetry.noOp(),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /**
     * 构造 MCP 文本工具结果。
     */
    private McpSchema.CallToolResult result(String json) {
        return new McpSchema.CallToolResult(
                List.of(new McpSchema.TextContent(json)),
                false);
    }

    /**
     * 构造包含不可变工单参数的已批准任务。
     */
    private ApprovalTask task(UUID projectId) {
        UUID taskId = UUID.randomUUID();
        ObjectNode arguments = MAPPER.createObjectNode()
                .put("title", "支付服务持续返回 502")
                .put("summary", "生产环境错误率超过阈值，需要创建工单跟踪处置")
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
