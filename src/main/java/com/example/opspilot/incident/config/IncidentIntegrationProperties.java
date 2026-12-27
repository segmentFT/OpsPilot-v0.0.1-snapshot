package com.example.opspilot.incident.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 故障工单交付的集中配置。
 *
 * <p>本地模式只更新 OpsPilot 自己的工单投影，适合开发、测试和未接入外部平台的部署。
 * GitLab 模式会在审批通过后创建 GitLab Incident，并通过项目映射把 OpsPilot 项目限制在
 * 明确允许的 GitLab 项目内。MCP 模式通过专用 SSE 客户端调用固定的查询与创建工具，
 * 同样只允许写入服务端配置的项目。模型和调用方不能在工具参数中指定任意外部项目。</p>
 *
 * @param mode {@code local}、{@code gitlab} 或 {@code mcp}
 * @param gitlab GitLab API、认证、工单属性和项目映射配置
 * @param mcp MCP SSE 地址、认证、工具契约和项目映射配置
 */
@ConfigurationProperties(prefix = "opspilot.incident")
public record IncidentIntegrationProperties(
        String mode,
        GitLab gitlab,
        Mcp mcp) {

    /** 本地工单投影模式。 */
    public static final String MODE_LOCAL = "local";

    /** GitLab Incident 外部交付模式。 */
    public static final String MODE_GITLAB = "gitlab";

    /** 通过受控 MCP 工具交付外部工单的模式。 */
    public static final String MODE_MCP = "mcp";

    /**
     * 规范化模式并在启用 GitLab 时执行完整配置校验。
     */
    @ConstructorBinding
    public IncidentIntegrationProperties {
        mode = normalize(mode, MODE_LOCAL);
        gitlab = gitlab == null ? GitLab.defaults() : gitlab;
        mcp = mcp == null ? Mcp.defaults() : mcp;
        if (!Set.of(MODE_LOCAL, MODE_GITLAB, MODE_MCP).contains(mode)) {
            throw new IllegalArgumentException("故障工单模式只能是 local、gitlab 或 mcp");
        }
        if (MODE_GITLAB.equals(mode)) {
            gitlab.validateEnabled();
        }
        if (MODE_MCP.equals(mode)) {
            mcp.validateEnabled();
        }
    }

    /**
     * MCP 工单服务器配置。
     *
     * <p>阶段三使用 MCP Java SDK 的 SSE 传输建立一条专用同步连接。远端服务器必须提供
     * “按来源键查询”和“创建工单”两个工具，并以文本内容返回约定 JSON。工具名称可以配置，
     * 但不能来自模型输入；项目映射也只能由运维配置提供。</p>
     *
     * @param baseUrl MCP SSE 服务基础地址
     * @param sseEndpoint MCP SSE 握手端点，必须是以斜线开头的相对路径
     * @param bearerToken 可选 Bearer Token，只进入 Authorization 请求头
     * @param timeout 初始化和工具调用的统一超时
     * @param serverName MCP 初始化结果中预期的服务器名称
     * @param findTool 按项目和来源键查询既有工单的工具名
     * @param createTool 创建外部工单的工具名
     * @param maxResponseCharacters 单次工具文本结果允许的最大字符数
     * @param projectMappings OpsPilot 项目到 MCP 外部项目键的白名单映射
     */
    public record Mcp(
            String baseUrl,
            String sseEndpoint,
            String bearerToken,
            Duration timeout,
            String serverName,
            String findTool,
            String createTool,
            int maxResponseCharacters,
            List<ProjectMapping> projectMappings) {

        /** MCP 工具名称允许的保守字符集合。 */
        private static final String TOOL_NAME_PATTERN = "[A-Za-z0-9_.-]{1,128}";

        /**
         * 规范化 MCP 配置并校验不会依赖运行时模型输入的边界字段。
         */
        public Mcp {
            baseUrl = trim(baseUrl);
            sseEndpoint = trim(sseEndpoint);
            bearerToken = bearerToken == null ? "" : bearerToken;
            timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
            serverName = trim(serverName);
            findTool = trim(findTool);
            createTool = trim(createTool);
            maxResponseCharacters = maxResponseCharacters <= 0 ? 32_768 : maxResponseCharacters;
            projectMappings = projectMappings == null ? List.of() : List.copyOf(projectMappings);

            if (timeout.compareTo(Duration.ofMillis(100)) < 0
                    || timeout.compareTo(Duration.ofSeconds(30)) > 0) {
                throw new IllegalArgumentException("MCP 请求超时必须位于 100 毫秒到 30 秒之间");
            }
            if (maxResponseCharacters < 1_024 || maxResponseCharacters > 131_072) {
                throw new IllegalArgumentException("MCP 工具结果字符上限必须位于 1024 到 131072 之间");
            }
            validatePrintable(serverName, 200, "MCP 服务器名称");
            validateToolName(findTool, "MCP 查询工具名称");
            validateToolName(createTool, "MCP 创建工具名称");
            if (findTool.equals(createTool)) {
                throw new IllegalArgumentException("MCP 查询工具和创建工具不能使用同一名称");
            }
            if (!bearerToken.isBlank() && containsControlCharacter(bearerToken)) {
                throw new IllegalArgumentException("MCP Bearer Token 不能包含控制字符");
            }
            Set<UUID> projectIds = new LinkedHashSet<>();
            for (ProjectMapping mapping : projectMappings) {
                if (mapping == null || !projectIds.add(mapping.projectId())) {
                    throw new IllegalArgumentException("MCP 项目映射不能包含空项或重复项目");
                }
            }
        }

        /**
         * 返回不会在本地模式下主动连接网络的 MCP 默认配置。
         *
         * @return MCP 模式的基础默认值
         */
        public static Mcp defaults() {
            return new Mcp(
                    "http://localhost:8090",
                    "/sse",
                    "",
                    Duration.ofSeconds(10),
                    "incident-mcp-server",
                    "incident_find_by_source",
                    "incident_create",
                    32_768,
                    List.of());
        }

        /**
         * 根据当前 OpsPilot 项目解析允许传给 MCP 工具的外部项目键。
         *
         * @param projectId 当前审批任务所属项目
         * @return 外部项目键；没有映射时返回空字符串
         */
        public String externalProjectFor(UUID projectId) {
            if (projectId == null) {
                return "";
            }
            return projectMappings.stream()
                    .filter(mapping -> mapping.projectId().equals(projectId))
                    .map(ProjectMapping::externalProject)
                    .findFirst()
                    .orElse("");
        }

        /**
         * MCP 模式启动前校验传输地址、SSE 路径和项目白名单。
         */
        private void validateEnabled() {
            validateHttpUrl(baseUrl, "MCP 服务地址");
            if (!sseEndpoint.startsWith("/") || sseEndpoint.length() > 300
                    || sseEndpoint.contains("?") || sseEndpoint.contains("#")
                    || containsControlCharacter(sseEndpoint)) {
                throw new IllegalArgumentException("MCP SSE 端点必须是不含查询参数的安全相对路径");
            }
            if (projectMappings.isEmpty()) {
                throw new IllegalArgumentException("MCP 模式至少需要一条项目映射");
            }
        }
    }

    /**
     * GitLab Issues API 配置。
     *
     * @param baseUrl GitLab REST API v4 基础地址，例如 {@code https://gitlab.example.com/api/v4}
     * @param privateToken 只写入 {@code PRIVATE-TOKEN} 请求头的访问令牌
     * @param timeout HTTP 连接和读取超时
     * @param confidential 是否创建为机密工单
     * @param issueType GitLab 工单类型，阶段三默认使用 {@code incident}
     * @param severity Incident 严重级别
     * @param labels 创建工单时附加的受控标签
     * @param projectMappings OpsPilot 项目到 GitLab 项目 ID 或路径的白名单映射
     */
    public record GitLab(
            String baseUrl,
            String privateToken,
            Duration timeout,
            boolean confidential,
            String issueType,
            String severity,
            List<String> labels,
            List<ProjectMapping> projectMappings) {

        /**
         * 清理非敏感配置并验证超时、枚举和项目映射边界。
         */
        public GitLab {
            baseUrl = trim(baseUrl);
            privateToken = privateToken == null ? "" : privateToken;
            timeout = timeout == null ? Duration.ofSeconds(5) : timeout;
            issueType = normalize(issueType, "incident");
            severity = normalize(severity, "unknown");
            labels = normalizeLabels(labels);
            projectMappings = projectMappings == null ? List.of() : List.copyOf(projectMappings);

            if (timeout.compareTo(Duration.ofMillis(100)) < 0
                    || timeout.compareTo(Duration.ofSeconds(30)) > 0) {
                throw new IllegalArgumentException("GitLab 请求超时必须位于 100 毫秒到 30 秒之间");
            }
            if (!Set.of("issue", "incident", "task").contains(issueType)) {
                throw new IllegalArgumentException("GitLab 工单类型只能是 issue、incident 或 task");
            }
            if (!Set.of("unknown", "low", "medium", "high", "critical").contains(severity)) {
                throw new IllegalArgumentException("GitLab Incident 严重级别不合法");
            }
            Set<UUID> projectIds = new LinkedHashSet<>();
            for (ProjectMapping mapping : projectMappings) {
                if (mapping == null || !projectIds.add(mapping.projectId())) {
                    throw new IllegalArgumentException("GitLab 项目映射不能包含空项或重复项目");
                }
            }
        }

        /**
         * 返回不会访问外部平台的默认 GitLab 配置。
         *
         * @return 本地模式下使用的安全默认值
         */
        public static GitLab defaults() {
            return new GitLab(
                    "https://gitlab.com/api/v4",
                    "",
                    Duration.ofSeconds(5),
                    true,
                    "incident",
                    "unknown",
                    List.of("opspilot"),
                    List.of());
        }

        /**
         * 根据当前 OpsPilot 项目解析允许写入的 GitLab 项目。
         *
         * @param projectId 当前审批任务所属项目
         * @return GitLab 数字项目 ID 或命名空间路径；未配置时返回空字符串
         */
        public String externalProjectFor(UUID projectId) {
            if (projectId == null) {
                return "";
            }
            return projectMappings.stream()
                    .filter(mapping -> mapping.projectId().equals(projectId))
                    .map(ProjectMapping::externalProject)
                    .findFirst()
                    .orElse("");
        }

        /**
         * GitLab 模式启动前校验地址、令牌和至少一条项目映射。
         */
        private void validateEnabled() {
            validateHttpUrl(baseUrl);
            if (privateToken.isBlank() || containsControlCharacter(privateToken)) {
                throw new IllegalArgumentException("GitLab 模式必须配置不含控制字符的访问令牌");
            }
            if (projectMappings.isEmpty()) {
                throw new IllegalArgumentException("GitLab 模式至少需要一条项目映射");
            }
        }
    }

    /**
     * OpsPilot 项目到外部工单项目的固定映射。
     *
     * @param projectId OpsPilot 项目标识
     * @param externalProject GitLab 项目路径、Jira 项目键或 MCP 服务器约定的项目标识
     */
    public record ProjectMapping(UUID projectId, String externalProject) {

        /**
         * 校验映射身份完整，并拒绝可能污染请求路径的控制字符。
         */
        public ProjectMapping {
            externalProject = trim(externalProject);
            if (projectId == null) {
                throw new IllegalArgumentException("外部工单项目映射必须指定 OpsPilot project-id");
            }
            if (externalProject.isBlank() || externalProject.length() > 300
                    || containsControlCharacter(externalProject)) {
                throw new IllegalArgumentException("外部工单项目必须为 1 到 300 个可打印字符");
            }
        }
    }

    /**
     * 验证外部地址只使用 HTTP 或 HTTPS，并禁止在 URL 中携带用户名密码。
     */
    private static void validateHttpUrl(String value) {
        validateHttpUrl(value, "GitLab API 地址");
    }

    /**
     * 验证指定外部地址只使用 HTTP 或 HTTPS，并禁止在 URL 中携带用户名密码。
     */
    private static void validateHttpUrl(String value, String fieldName) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(fieldName + "不合法", exception);
        }
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getUserInfo() != null) {
            throw new IllegalArgumentException(fieldName + "必须是未携带凭据的 HTTP/HTTPS 地址");
        }
    }

    /**
     * 校验 MCP 工具名称使用保守字符集，避免控制字符或空白污染协议请求。
     */
    private static void validateToolName(String value, String fieldName) {
        if (value == null || !value.matches(Mcp.TOOL_NAME_PATTERN)) {
            throw new IllegalArgumentException(fieldName + "必须由字母、数字、点、下划线或连字符组成");
        }
    }

    /**
     * 校验需要参与协议匹配的文本为有界可打印字符串。
     */
    private static void validatePrintable(String value, int maxLength, String fieldName) {
        if (value == null || value.isBlank() || value.length() > maxLength
                || containsControlCharacter(value)) {
            throw new IllegalArgumentException(fieldName + "必须为 1 到 " + maxLength + " 个可打印字符");
        }
    }

    /**
     * 清理并限制 GitLab 标签，避免超长配置扩大外部请求体。
     */
    private static List<String> normalizeLabels(List<String> source) {
        if (source == null) {
            return List.of();
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String value : source) {
            String label = trim(value);
            if (label.isBlank() || label.length() > 100 || containsControlCharacter(label)) {
                throw new IllegalArgumentException("GitLab 标签必须为 1 到 100 个可打印字符");
            }
            normalized.add(label);
        }
        if (normalized.size() > 20) {
            throw new IllegalArgumentException("GitLab 工单标签不能超过 20 个");
        }
        return List.copyOf(normalized);
    }

    /**
     * 使用默认值规范化不区分大小写的配置项。
     */
    private static String normalize(String value, String defaultValue) {
        return value == null || value.isBlank()
                ? defaultValue
                : value.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 将可空字符串转换为非空的去首尾空白形式。
     */
    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * 检查配置字段中是否存在换行或其他控制字符。
     */
    private static boolean containsControlCharacter(String value) {
        return value != null && value.chars().anyMatch(Character::isISOControl);
    }
}
