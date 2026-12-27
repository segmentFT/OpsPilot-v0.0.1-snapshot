package com.example.opspilot.incident.integration;

import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.example.opspilot.incident.config.IncidentIntegrationProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.Observation;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 使用 GitLab Issues API 创建和恢复查询 Incident 的外部网关。
 *
 * <p>每张工单描述末尾写入只由服务端生成的 {@code OpsPilot-Source} 标记。重试会先按该标记
 * 搜索项目内全部状态的工单，解决“GitLab 已创建成功但本地没有收到响应”时的重复创建问题。
 * 外部项目只能来自配置白名单，不能由模型参数决定。</p>
 */
public class GitLabIncidentTicketGateway implements IncidentTicketGateway {

    private final RestClient restClient;
    private final IncidentIntegrationProperties.GitLab properties;
    private final ObjectMapper objectMapper;
    private final OpsPilotTelemetry telemetry;
    private final Clock clock;

    /**
     * 创建 GitLab 工单网关。
     *
     * @param restClient 已配置基础地址、超时和 PRIVATE-TOKEN 的专用客户端
     * @param properties GitLab 工单属性和项目映射
     * @param objectMapper JSON 请求构造器
     * @param telemetry 外部工单指标和链路记录器
     * @param clock 可替换的业务时钟
     */
    public GitLabIncidentTicketGateway(
            RestClient restClient,
            IncidentIntegrationProperties.GitLab properties,
            ObjectMapper objectMapper,
            OpsPilotTelemetry telemetry,
            Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.telemetry = telemetry;
        this.clock = clock;
    }

    /**
     * 返回 GitLab 提供方标识。
     *
     * @return {@code gitlab}
     */
    @Override
    public String provider() {
        return "gitlab";
    }

    /**
     * 解析项目白名单，未映射项目不能执行外部写操作。
     *
     * @param projectId OpsPilot 项目标识
     * @return GitLab 项目 ID 或路径
     * @throws IncidentDeliveryException 项目没有配置映射时抛出
     */
    @Override
    public String externalProjectKey(UUID projectId) {
        String externalProject = properties.externalProjectFor(projectId);
        if (externalProject.isBlank()) {
            throw new IncidentDeliveryException(
                    "unmapped_project",
                    "当前项目尚未配置外部工单目标，不能创建 GitLab Incident");
        }
        return externalProject;
    }

    /**
     * 先按来源标记恢复查询既有工单，未找到时再创建新的 GitLab Incident。
     */
    @Override
    public IncidentTicketReference createOrFind(ApprovalTask task, String sourceKey) {
        String externalProject = externalProjectKey(task.projectId());
        long startedNanos = System.nanoTime();
        String outcome = "failed";
        Throwable failure = null;
        Observation observation = telemetry.startObservation(
                "opspilot.incident.delivery",
                "incident delivery gitlab",
                Map.of("provider", provider()),
                Map.of(
                        "project.id", task.projectId().toString(),
                        "approval.task.id", task.id().toString(),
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
        } catch (ResourceAccessException exception) {
            failure = exception;
            if (hasTimeoutCause(exception)) {
                outcome = "timeout";
                throw new IncidentDeliveryException("timeout", "GitLab 工单服务请求超时，请使用原审批任务重试");
            }
            outcome = "unavailable";
            throw new IncidentDeliveryException("unavailable", "GitLab 工单服务暂时不可用，请稍后重试");
        } catch (RestClientException | IllegalStateException exception) {
            failure = exception;
            outcome = "unavailable";
            throw new IncidentDeliveryException("unavailable", "GitLab 工单服务暂时不可用，请稍后重试");
        } finally {
            telemetry.recordIncidentDelivery(provider(), outcome, System.nanoTime() - startedNanos);
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 搜索当前 GitLab 项目中包含稳定来源标记的工单，并再次核对完整描述。
     */
    private IncidentTicketReference findExisting(String externalProject, String sourceKey) {
        JsonNode response = restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .pathSegment("projects", externalProject, "issues")
                        .queryParam("search", sourceKey)
                        .queryParam("in", "description")
                        .queryParam("state", "all")
                        .queryParam("per_page", 20)
                        .build())
                .retrieve()
                .onStatus(HttpStatusCode::isError, (request, responseBody) -> {
                    throw new IncidentDeliveryException(
                            "unavailable", "GitLab 工单查询失败，请稍后重试");
                })
                .body(JsonNode.class);
        if (response == null || !response.isArray()) {
            throw new IncidentDeliveryException("invalid_response", "GitLab 返回了无法识别的工单查询结果");
        }
        for (JsonNode issue : response) {
            if (issue.path("description").asText("").contains(sourceKey)) {
                return toReference(externalProject, issue, true);
            }
        }
        return null;
    }

    /**
     * 使用审批固化参数创建 GitLab Incident，认证信息由专用客户端请求头提供。
     */
    private IncidentTicketReference create(
            String externalProject,
            ApprovalTask task,
            String sourceKey) {
        JsonNode arguments = task.requestArguments();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", normalizeTitle(arguments.path("title").asText()));
        body.put("description", buildDescription(task, sourceKey));
        body.put("confidential", properties.confidential());
        body.put("issue_type", properties.issueType());
        body.put("severity", properties.severity());
        if (!properties.labels().isEmpty()) {
            body.put("labels", String.join(",", properties.labels()));
        }
        JsonNode response = restClient.post()
                .uri(uriBuilder -> uriBuilder.pathSegment("projects", externalProject, "issues").build())
                .body(body)
                .retrieve()
                .onStatus(HttpStatusCode::isError, (request, responseBody) -> {
                    throw new IncidentDeliveryException(
                            "unavailable", "GitLab 工单创建失败，请使用原审批任务重试");
                })
                .body(JsonNode.class);
        return toReference(externalProject, response, false);
    }

    /**
     * 构造只包含已审批业务内容和稳定来源标记的 Markdown 描述。
     */
    private String buildDescription(ApprovalTask task, String sourceKey) {
        JsonNode arguments = task.requestArguments();
        String service = normalizeText(arguments.path("service").asText(), 100);
        String summary = normalizeText(arguments.path("summary").asText(), 2_000);
        return """
                ## 故障摘要

                %s

                ## 责任服务

                `%s`

                ## OpsPilot 审批信息

                - 审批任务：`%s`
                - 项目标识：`%s`
                - 来源标记：`%s`

                OpsPilot-Source: %s
                """.formatted(
                summary,
                service.replace("`", "'"),
                task.id(),
                task.projectId(),
                sourceKey,
                sourceKey);
    }

    /**
     * 校验 GitLab 响应并转换为有限的外部引用，避免把完整响应保存进审批结果。
     */
    private IncidentTicketReference toReference(
            String externalProject,
            JsonNode issue,
            boolean reused) {
        if (issue == null || !issue.isObject()
                || issue.path("id").asText("").isBlank()
                || issue.path("iid").asText("").isBlank()) {
            throw new IncidentDeliveryException("invalid_response", "GitLab 返回了无法识别的工单数据");
        }
        String url = normalizeWebUrl(issue.path("web_url").asText(""));
        return new IncidentTicketReference(
                provider(),
                externalProject,
                issue.path("id").asText(),
                "#" + issue.path("iid").asText(),
                issue.path("state").asText("opened").toUpperCase(java.util.Locale.ROOT),
                url,
                reused);
    }

    /**
     * 将标题压缩为 GitLab 可接受的单行安全文本。
     */
    private String normalizeTitle(String value) {
        String title = normalizeText(value, 200).replaceAll("\\s+", " ").trim();
        if (title.isBlank()) {
            throw new IncidentDeliveryException("invalid_response", "审批工单标题为空，不能创建外部工单");
        }
        return title;
    }

    /**
     * 移除非换行控制字符并限制外部请求中的业务文本长度。
     */
    private String normalizeText(String value, int maxLength) {
        String normalized = value == null ? "" : value.replace("\r\n", "\n").replace('\r', '\n');
        normalized = normalized.chars()
                .filter(character -> character == '\n' || character == '\t' || !Character.isISOControl(character))
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString()
                .trim();
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength);
    }

    /**
     * 只保存 HTTP/HTTPS 且长度受限的 GitLab 页面地址。
     */
    private String normalizeWebUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(value);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null || value.length() > 1_000) {
                return null;
            }
            return value;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * 判断资源访问异常链中是否包含连接或读取超时。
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
