package com.example.opspilot.incident.integration;

import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.example.opspilot.incident.config.IncidentIntegrationProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.Observation;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;

import java.net.URI;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 通过受控 MCP 工具查询或创建外部故障工单的交付网关。
 *
 * <p>该网关不会把 MCP 工具暴露给模型，而是由 {@code incident.create} 的获批执行器调用。
 * 每次执行先调用只读查询工具恢复已有工单，未命中后才调用创建工具；项目键来自服务端白名单，
 * 来源键来自审批任务 ID，远端服务器不能通过模型参数扩大写入范围。</p>
 *
 * <p>MCP 0.10 的工具结果以内容列表返回。本实现只接受文本内容，并要求文本是约定 JSON，
 * 从而拒绝图片、嵌入资源、超长内容和结构不明的响应，避免把不受控下游数据写入审批结果。</p>
 */
public class McpIncidentTicketGateway implements IncidentTicketGateway {

    private final McpSyncClient client;
    private final IncidentIntegrationProperties.Mcp properties;
    private final ObjectMapper objectMapper;
    private final OpsPilotTelemetry telemetry;
    private final Clock clock;

    /**
     * 创建 MCP 工单网关并立即核对服务器身份和必需工具。
     *
     * @param client 已完成 initialize 握手的 MCP 同步客户端
     * @param properties MCP 服务器、工具名称和项目映射配置
     * @param objectMapper 工具参数与响应 JSON 映射器
     * @param telemetry 外部工单指标和链路记录器
     * @param clock 可替换的业务时间源
     * @throws IllegalStateException 客户端未初始化、服务器名称不匹配或必需工具缺失时抛出
     */
    public McpIncidentTicketGateway(
            McpSyncClient client,
            IncidentIntegrationProperties.Mcp properties,
            ObjectMapper objectMapper,
            OpsPilotTelemetry telemetry,
            Clock clock) {
        this.client = client;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.telemetry = telemetry;
        this.clock = clock;
        validateServerContract();
    }

    /**
     * 返回用于数据库投影和低基数指标的稳定提供方名称。
     *
     * @return {@code mcp}
     */
    @Override
    public String provider() {
        return "mcp";
    }

    /**
     * 从项目白名单解析 MCP 工具允许访问的外部项目。
     *
     * @param projectId OpsPilot 项目标识
     * @return MCP 工单服务器理解的外部项目键
     * @throws IncidentDeliveryException 当前项目没有配置映射时抛出
     */
    @Override
    public String externalProjectKey(UUID projectId) {
        String externalProject = properties.externalProjectFor(projectId);
        if (externalProject.isBlank()) {
            throw new IncidentDeliveryException(
                    "unmapped_project",
                    "当前项目尚未配置 MCP 外部工单目标，不能创建故障工单");
        }
        return externalProject;
    }

    /**
     * 先通过 MCP 查询工具恢复既有工单，未找到时再调用 MCP 创建工具。
     *
     * @param task 已通过审批且参数不可变的任务
     * @param sourceKey 写入外部系统并用于幂等恢复的稳定来源键
     * @return 已存在或新创建工单的有限引用
     */
    @Override
    public IncidentTicketReference createOrFind(ApprovalTask task, String sourceKey) {
        String externalProject = externalProjectKey(task.projectId());
        long startedNanos = System.nanoTime();
        String outcome = "failed";
        Throwable failure = null;
        Observation observation = telemetry.startObservation(
                "opspilot.incident.delivery",
                "incident delivery mcp",
                Map.of("provider", provider()),
                Map.of(
                        "project.id", task.projectId().toString(),
                        "approval.task.id", task.id().toString(),
                        "mcp.server.name", properties.serverName(),
                        "incident.delivery.started_at", clock.instant().toString()));
        try (Observation.Scope ignored = observation.openScope()) {
            IncidentTicketReference existing = findExisting(externalProject, sourceKey);
            if (existing != null) {
                outcome = "reused";
                return existing;
            }
            IncidentTicketReference created = create(externalProject, task, sourceKey);
            outcome = "created";
            return created;
        } catch (IncidentDeliveryException exception) {
            failure = exception;
            outcome = exception.outcome();
            throw exception;
        } catch (RuntimeException exception) {
            failure = exception;
            if (hasTimeoutCause(exception)) {
                outcome = "timeout";
                throw new IncidentDeliveryException("timeout", "MCP 工单服务请求超时，请使用原审批任务重试");
            }
            outcome = "unavailable";
            throw new IncidentDeliveryException("unavailable", "MCP 工单服务暂时不可用，请稍后重试");
        } finally {
            telemetry.recordIncidentDelivery(provider(), outcome, System.nanoTime() - startedNanos);
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 验证初始化结果中的服务器名称，并确认查询和创建工具同时存在。
     */
    private void validateServerContract() {
        if (client == null || !client.isInitialized()) {
            throw new IllegalStateException("MCP 工单客户端尚未完成初始化");
        }
        McpSchema.Implementation serverInfo = client.getServerInfo();
        if (serverInfo == null || !properties.serverName().equals(serverInfo.name())) {
            throw new IllegalStateException("MCP 工单服务器名称与配置不匹配");
        }
        McpSchema.ListToolsResult result;
        try {
            result = client.listTools();
        } catch (RuntimeException exception) {
            throw new IllegalStateException("无法读取 MCP 工单服务器工具目录");
        }
        Set<String> toolNames = result == null || result.tools() == null
                ? Set.of()
                : result.tools().stream().map(McpSchema.Tool::name).collect(Collectors.toUnmodifiableSet());
        if (!toolNames.contains(properties.findTool()) || !toolNames.contains(properties.createTool())) {
            throw new IllegalStateException("MCP 工单服务器缺少配置的查询或创建工具");
        }
    }

    /**
     * 调用只读查询工具，并把 found=true 的结果转换为已复用引用。
     */
    private IncidentTicketReference findExisting(String externalProject, String sourceKey) {
        JsonNode response = callJsonTool(properties.findTool(), Map.of(
                "project", externalProject,
                "sourceKey", sourceKey));
        JsonNode foundNode = response.get("found");
        if (foundNode == null || !foundNode.isBoolean()) {
            throw invalidResponse("MCP 工单查询结果缺少布尔字段 found");
        }
        if (!foundNode.booleanValue()) {
            return null;
        }
        return toReference(externalProject, requiredTicket(response), true);
    }

    /**
     * 使用审批固化的业务参数调用 MCP 创建工具。
     */
    private IncidentTicketReference create(
            String externalProject,
            ApprovalTask task,
            String sourceKey) {
        JsonNode arguments = task.requestArguments();
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("project", externalProject);
        input.put("sourceKey", sourceKey);
        input.put("title", normalizeText(arguments.path("title").asText(), 200, true));
        input.put("summary", normalizeText(arguments.path("summary").asText(), 2_000, false));
        input.put("service", normalizeText(arguments.path("service").asText(), 100, true));
        JsonNode response = callJsonTool(properties.createTool(), input);
        return toReference(externalProject, requiredTicket(response), false);
    }

    /**
     * 执行一个已经在启动阶段确认存在的 MCP 工具，并解析有限大小的文本 JSON 结果。
     */
    private JsonNode callJsonTool(String toolName, Map<String, Object> arguments) {
        McpSchema.CallToolResult result = client.callTool(new McpSchema.CallToolRequest(toolName, arguments));
        if (result == null) {
            throw invalidResponse("MCP 工具没有返回结果");
        }
        if (Boolean.TRUE.equals(result.isError())) {
            throw new IncidentDeliveryException("unavailable", "MCP 工单工具执行失败，请使用原审批任务重试");
        }
        String text = extractText(result.content());
        try {
            JsonNode response = objectMapper.readTree(text);
            if (response == null || !response.isObject()) {
                throw invalidResponse("MCP 工具必须返回 JSON 对象");
            }
            return response;
        } catch (JsonProcessingException exception) {
            throw invalidResponse("MCP 工具返回了无法解析的 JSON");
        }
    }

    /**
     * 合并 MCP 文本内容，同时拒绝其他内容类型和超长响应。
     */
    private String extractText(List<McpSchema.Content> content) {
        if (content == null || content.isEmpty()) {
            throw invalidResponse("MCP 工具没有返回文本内容");
        }
        StringBuilder text = new StringBuilder();
        for (McpSchema.Content item : content) {
            if (!(item instanceof McpSchema.TextContent textContent) || textContent.text() == null) {
                throw invalidResponse("MCP 工具返回了不受支持的非文本内容");
            }
            if (text.length() + textContent.text().length() > properties.maxResponseCharacters()) {
                throw invalidResponse("MCP 工具返回文本超过配置上限");
            }
            text.append(textContent.text());
        }
        if (text.isEmpty()) {
            throw invalidResponse("MCP 工具返回文本为空");
        }
        return text.toString();
    }

    /**
     * 从约定响应中取得 ticket 对象。
     */
    private JsonNode requiredTicket(JsonNode response) {
        JsonNode ticket = response.path("ticket");
        if (!ticket.isObject()) {
            throw invalidResponse("MCP 工具结果缺少 ticket 对象");
        }
        return ticket;
    }

    /**
     * 把 MCP 服务器的工单字段压缩为本地允许持久化的稳定引用。
     */
    private IncidentTicketReference toReference(
            String externalProject,
            JsonNode ticket,
            boolean reused) {
        String externalId = optionalText(ticket, "id", 100);
        String externalKey = optionalText(ticket, "key", 100);
        if (externalId == null && externalKey == null) {
            throw invalidResponse("MCP 工单必须至少返回 id 或 key");
        }
        String status = optionalText(ticket, "status", 50);
        if (status == null) {
            throw invalidResponse("MCP 工单缺少 status");
        }
        return new IncidentTicketReference(
                provider(),
                externalProject,
                externalId,
                externalKey,
                status.toUpperCase(Locale.ROOT),
                normalizeWebUrl(optionalText(ticket, "url", 1_000)),
                reused);
    }

    /**
     * 读取有界可打印字符串；空值返回 null，非法控制字符直接拒绝。
     */
    private String optionalText(JsonNode node, String field, int maxLength) {
        JsonNode valueNode = node.get(field);
        if (valueNode == null || valueNode.isNull() || valueNode.asText().isBlank()) {
            return null;
        }
        if (!valueNode.isTextual()) {
            throw invalidResponse("MCP 工单字段 " + field + " 必须是字符串");
        }
        String value = valueNode.textValue().trim();
        if (value.length() > maxLength || value.chars().anyMatch(Character::isISOControl)) {
            throw invalidResponse("MCP 工单字段 " + field + " 超出安全边界");
        }
        return value;
    }

    /**
     * 只接受无凭据的 HTTP/HTTPS 工单页面地址；空地址允许返回 null。
     */
    private String normalizeWebUrl(String value) {
        if (value == null) {
            return null;
        }
        try {
            URI uri = URI.create(value);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null) {
                throw invalidResponse("MCP 工单页面地址不合法");
            }
            return value;
        } catch (IllegalArgumentException exception) {
            throw invalidResponse("MCP 工单页面地址不合法");
        }
    }

    /**
     * 清理审批业务文本中的控制字符并限制发送给 MCP 服务器的长度。
     */
    private String normalizeText(String value, int maxLength, boolean singleLine) {
        String normalized = value == null ? "" : value.replace("\r\n", "\n").replace('\r', '\n');
        normalized = normalized.chars()
                .filter(character -> character == '\n' || character == '\t' || !Character.isISOControl(character))
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString()
                .trim();
        if (singleLine) {
            normalized = normalized.replaceAll("\\s+", " ");
        }
        if (normalized.isBlank()) {
            throw invalidResponse("审批工单参数为空，不能调用 MCP 创建工具");
        }
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength);
    }

    /**
     * 创建只包含安全中文摘要和稳定结果分类的响应异常。
     */
    private IncidentDeliveryException invalidResponse(String message) {
        return new IncidentDeliveryException("invalid_response", message);
    }

    /**
     * 判断 MCP SDK 异常链是否包含连接、读取或异步等待超时。
     */
    private boolean hasTimeoutCause(Throwable exception) {
        for (Throwable current = exception; current != null; current = current.getCause()) {
            if (current instanceof java.net.SocketTimeoutException
                    || current instanceof java.net.http.HttpTimeoutException
                    || current instanceof java.util.concurrent.TimeoutException) {
                return true;
            }
        }
        return false;
    }
}
