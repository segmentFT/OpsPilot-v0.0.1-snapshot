package com.example.opspilot.incident.config;

import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.example.opspilot.incident.integration.GitLabIncidentTicketGateway;
import com.example.opspilot.incident.integration.IncidentTicketGateway;
import com.example.opspilot.incident.integration.McpIncidentTicketGateway;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Clock;

/**
 * 故障工单外部集成的 Spring 配置入口。
 *
 * <p>只有显式选择 {@code gitlab} 或 {@code mcp} 时才创建对应网络客户端。默认本地模式
 * 不会读取外部凭据或访问网络，便于本地开发和自动化测试稳定运行。MCP 客户端是工单模块
 * 私有依赖，不会自动转换为模型可直接调用的 ToolCallback。</p>
 */
@Configuration
@EnableConfigurationProperties(IncidentIntegrationProperties.class)
public class IncidentIntegrationConfiguration {

    /**
     * 创建 GitLab Incident 网关。
     *
     * @param properties 工单集成配置
     * @param objectMapper JSON 请求和响应映射器
     * @param telemetry 指标与链路组件
     * @return 使用 GitLab Issues API 的获批工单交付网关
     */
    @Bean
    @ConditionalOnProperty(prefix = "opspilot.incident", name = "mode", havingValue = "gitlab")
    public IncidentTicketGateway gitLabIncidentTicketGateway(
            IncidentIntegrationProperties properties,
            ObjectMapper objectMapper,
            OpsPilotTelemetry telemetry) {
        IncidentIntegrationProperties.GitLab gitlab = properties.gitlab();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(gitlab.timeout());
        requestFactory.setReadTimeout(gitlab.timeout());
        RestClient restClient = RestClient.builder()
                .baseUrl(gitlab.baseUrl())
                .requestFactory(requestFactory)
                .defaultHeader("PRIVATE-TOKEN", gitlab.privateToken())
                .build();
        return new GitLabIncidentTicketGateway(
                restClient, gitlab, objectMapper, telemetry, Clock.systemUTC());
    }

    /**
     * 创建并初始化工单模块专用的同步 MCP 客户端。
     *
     * <p>认证令牌只通过 HTTP Authorization 请求头发送。客户端初始化失败会阻止 MCP 模式
     * 启动，避免应用在审批执行时才发现协议或网络配置错误。</p>
     *
     * @param properties 工单集成配置
     * @param objectMapper MCP JSON-RPC 编解码使用的映射器
     * @return 已完成 initialize 握手的同步 MCP 客户端
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "opspilot.incident", name = "mode", havingValue = "mcp")
    public McpSyncClient incidentMcpClient(
            IncidentIntegrationProperties properties,
            ObjectMapper objectMapper) {
        IncidentIntegrationProperties.Mcp mcp = properties.mcp();
        HttpClientSseClientTransport.Builder transportBuilder = HttpClientSseClientTransport
                .builder(mcp.baseUrl())
                .sseEndpoint(mcp.sseEndpoint())
                .objectMapper(objectMapper)
                .customizeClient(builder -> builder.connectTimeout(mcp.timeout()));
        if (!mcp.bearerToken().isBlank()) {
            transportBuilder.customizeRequest(builder -> builder.header(
                    "Authorization", "Bearer " + mcp.bearerToken()));
        }
        McpSyncClient client = McpClient.sync(transportBuilder.build())
                .requestTimeout(mcp.timeout())
                .initializationTimeout(mcp.timeout())
                .clientInfo(new McpSchema.Implementation("opspilot-incident-client", "2.0"))
                .build();
        try {
            client.initialize();
            return client;
        } catch (RuntimeException exception) {
            try {
                client.closeGracefully();
            } catch (RuntimeException ignored) {
                // 初始化已经失败，关闭异常不能覆盖原始启动结论，也不能把下游细节带入启动日志。
            }
            throw new IllegalStateException("MCP 工单服务器初始化失败，请检查地址、认证和协议兼容性");
        }
    }

    /**
     * 创建使用 MCP 查询和创建工具的工单交付网关。
     *
     * @param client 已初始化的工单专用 MCP 客户端
     * @param properties 工单集成配置
     * @param objectMapper 工具参数和文本 JSON 结果映射器
     * @param telemetry 指标与链路组件
     * @return 受审批执行器控制的 MCP 工单网关
     */
    @Bean
    @ConditionalOnProperty(prefix = "opspilot.incident", name = "mode", havingValue = "mcp")
    public IncidentTicketGateway mcpIncidentTicketGateway(
            McpSyncClient client,
            IncidentIntegrationProperties properties,
            ObjectMapper objectMapper,
            OpsPilotTelemetry telemetry) {
        return new McpIncidentTicketGateway(
                client, properties.mcp(), objectMapper, telemetry, Clock.systemUTC());
    }
}
