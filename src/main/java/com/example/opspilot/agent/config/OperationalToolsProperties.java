package com.example.opspilot.agent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 实时运维只读工具的集中配置。
 *
 * <p>该配置把模型可见的服务别名映射为日志平台和监控平台使用的标签值。映射同时绑定项目标识，
 * 因此即使模型或用户提交了其他项目的服务名称，也不能越过当前 Agent 请求所属的项目边界。</p>
 *
 * <p>日志和监控数据源可以独立选择本地占位模式或真实数据源模式。真实模式下只允许应用根据
 * 受控参数生成 LogQL/PromQL，模型不能直接提交查询语言，从而避免任意索引、标签和数据范围查询。</p>
 *
 * @param serviceTargets 允许查询的项目与服务映射
 * @param log 日志数据源配置
 * @param metric 监控数据源配置
 */
@ConfigurationProperties(prefix = "opspilot.operational-tools")
public record OperationalToolsProperties(
        List<ServiceTarget> serviceTargets,
        LogSource log,
        MetricSource metric) {

    private static final Pattern LABEL_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern CATALOG_KEY = Pattern.compile("[a-z][a-z0-9_]{1,63}");

    /**
     * 规范化全部配置并验证服务映射不会在同一项目内产生歧义。
     *
     * @throws IllegalArgumentException 数据源模式、地址、标签或服务映射不符合安全约束时抛出
     */
    @ConstructorBinding
    public OperationalToolsProperties {
        serviceTargets = serviceTargets == null ? List.of() : List.copyOf(serviceTargets);
        log = log == null ? LogSource.localDefaults() : log;
        metric = metric == null ? MetricSource.localDefaults() : metric;

        Set<String> scopedServices = new LinkedHashSet<>();
        for (ServiceTarget target : serviceTargets) {
            if (target == null) {
                throw new IllegalArgumentException("实时运维服务映射不能包含空项");
            }
            String key = target.projectId() + ":" + normalizeService(target.service());
            if (!scopedServices.add(key)) {
                throw new IllegalArgumentException("同一项目不能重复配置服务映射：" + target.service());
            }
        }
    }

    /**
     * 将外部输入中的服务名称转换为配置匹配使用的稳定形式。
     *
     * @param service 原始服务名称
     * @return 去除首尾空白并转换为小写后的服务名称
     */
    public static String normalizeService(String service) {
        return service == null ? "" : service.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 一个项目内可由 Agent 查询的服务目标。
     *
     * @param projectId 服务所属项目，必须与工具调用上下文完全一致
     * @param service 模型调用工具时使用的稳定服务名称
     * @param logLabelValue Loki 日志流中的服务标签值；不接日志时可留空
     * @param metricLabelValue Prometheus 时序中的服务标签值；不接监控时可留空
     */
    public record ServiceTarget(
            UUID projectId,
            String service,
            String logLabelValue,
            String metricLabelValue) {

        /**
         * 清理映射字段并确保项目和服务身份完整。
         */
        public ServiceTarget {
            if (projectId == null) {
                throw new IllegalArgumentException("实时运维服务映射必须指定 project-id");
            }
            service = service == null ? "" : service.trim();
            logLabelValue = logLabelValue == null ? "" : logLabelValue.trim();
            metricLabelValue = metricLabelValue == null ? "" : metricLabelValue.trim();
            if (service.isBlank() || service.length() > 100) {
                throw new IllegalArgumentException("实时运维服务名称长度必须位于 1 到 100 之间");
            }
            if (containsControlCharacter(service)
                    || containsControlCharacter(logLabelValue)
                    || containsControlCharacter(metricLabelValue)) {
                throw new IllegalArgumentException("实时运维服务名称和标签值不能包含控制字符");
            }
            if (logLabelValue.length() > 200 || metricLabelValue.length() > 200) {
                throw new IllegalArgumentException("外部数据源服务标签值不能超过 200 个字符");
            }
        }
    }

    /**
     * Loki 日志查询配置。
     *
     * @param mode {@code local} 表示返回明确的无实时数据结果，{@code loki} 表示查询真实 Loki
     * @param baseUrl Loki HTTP API 基础地址
     * @param bearerToken 可选 Bearer Token，只写入请求头，不进入工具结果或日志
     * @param tenantId 可选 Loki 多租户标识
     * @param serviceLabel Loki 日志流中用于限定服务范围的标签名
     * @param timeout HTTP 连接和读取超时
     * @param maxEntries 单次最多返回给模型的日志条数
     * @param maxMessageCharacters 单条日志最多返回的字符数
     */
    public record LogSource(
            String mode,
            String baseUrl,
            String bearerToken,
            String tenantId,
            String serviceLabel,
            Duration timeout,
            int maxEntries,
            int maxMessageCharacters) {

        /**
         * 规范化并验证日志数据源配置。
         */
        public LogSource {
            mode = normalizeMode(mode, "local");
            baseUrl = trim(baseUrl);
            bearerToken = bearerToken == null ? "" : bearerToken;
            tenantId = trim(tenantId);
            serviceLabel = trim(serviceLabel);
            if (!"local".equals(mode) && !"loki".equals(mode)) {
                throw new IllegalArgumentException("日志工具模式只能是 local 或 loki");
            }
            if ("loki".equals(mode)) {
                validateHttpUrl(baseUrl, "Loki");
                validateLabelName(serviceLabel, "Loki 服务标签名");
            }
            if (tenantId.length() > 200 || containsControlCharacter(tenantId)) {
                throw new IllegalArgumentException("Loki 租户标识不能超过 200 个字符或包含控制字符");
            }
            if (!bearerToken.isBlank() && containsControlCharacter(bearerToken)) {
                throw new IllegalArgumentException("Loki Bearer Token 不能包含控制字符");
            }
            validateTimeout(timeout, "Loki");
            if (maxEntries < 1 || maxEntries > 200) {
                throw new IllegalArgumentException("Loki 单次日志条数必须位于 1 到 200 之间");
            }
            if (maxMessageCharacters < 100 || maxMessageCharacters > 10_000) {
                throw new IllegalArgumentException("Loki 单条日志字符数必须位于 100 到 10000 之间");
            }
        }

        /**
         * 创建不访问任何外部日志系统的安全默认配置。
         *
         * @return 本地日志模式配置
         */
        public static LogSource localDefaults() {
            return new LogSource("local", "", "", "", "service",
                    Duration.ofSeconds(5), 50, 1_000);
        }
    }

    /**
     * Prometheus 指标查询配置。
     *
     * @param mode {@code local} 表示不访问外部系统，{@code prometheus} 表示查询真实 Prometheus
     * @param baseUrl Prometheus HTTP API 基础地址
     * @param bearerToken 可选 Bearer Token
     * @param timeout HTTP 连接和读取超时
     * @param minStep 区间查询允许使用的最小步长
     * @param maxSeries 最多返回给模型的时序数量
     * @param maxSamplesPerSeries 计算查询步长时允许每条时序包含的最大样本数
     * @param recentSamples 每条时序返回给模型的最近样本数
     * @param queries 受控指标名到 PromQL 模板的映射，模板必须包含 {@code {{service}}}
     * @param aliases 用户常见指标名称到受控指标名的映射
     */
    public record MetricSource(
            String mode,
            String baseUrl,
            String bearerToken,
            Duration timeout,
            Duration minStep,
            int maxSeries,
            int maxSamplesPerSeries,
            int recentSamples,
            Map<String, String> queries,
            Map<String, String> aliases) {

        /**
         * 规范化指标目录并确保所有别名最终指向受控 PromQL 模板。
         */
        public MetricSource {
            mode = normalizeMode(mode, "local");
            baseUrl = trim(baseUrl);
            bearerToken = bearerToken == null ? "" : bearerToken;
            if (!"local".equals(mode) && !"prometheus".equals(mode)) {
                throw new IllegalArgumentException("监控工具模式只能是 local 或 prometheus");
            }
            if ("prometheus".equals(mode)) {
                validateHttpUrl(baseUrl, "Prometheus");
            }
            if (!bearerToken.isBlank() && containsControlCharacter(bearerToken)) {
                throw new IllegalArgumentException("Prometheus Bearer Token 不能包含控制字符");
            }
            validateTimeout(timeout, "Prometheus");
            if (minStep == null || minStep.isNegative() || minStep.isZero()
                    || minStep.compareTo(Duration.ofMinutes(10)) > 0) {
                throw new IllegalArgumentException("Prometheus 最小步长必须大于 0 且不超过 10 分钟");
            }
            if (maxSeries < 1 || maxSeries > 100) {
                throw new IllegalArgumentException("Prometheus 最大时序数必须位于 1 到 100 之间");
            }
            if (maxSamplesPerSeries < 10 || maxSamplesPerSeries > 2_000) {
                throw new IllegalArgumentException("Prometheus 单时序最大样本数必须位于 10 到 2000 之间");
            }
            if (recentSamples < 1 || recentSamples > 100 || recentSamples > maxSamplesPerSeries) {
                throw new IllegalArgumentException("Prometheus 最近样本数必须位于 1 到 100 之间且不超过最大样本数");
            }
            queries = normalizeQueries(queries);
            aliases = normalizeAliases(aliases, queries.keySet());
            if ("prometheus".equals(mode) && queries.isEmpty()) {
                throw new IllegalArgumentException("Prometheus 模式至少需要配置一个受控指标查询");
            }
        }

        /**
         * 创建不访问任何外部监控系统的安全默认配置。
         *
         * @return 本地监控模式配置
         */
        public static MetricSource localDefaults() {
            return new MetricSource("local", "", "", Duration.ofSeconds(5),
                    Duration.ofSeconds(15), 10, 240, 10, Map.of(), Map.of());
        }

        /**
         * 根据配置目录解析模型传入的指标名称。
         *
         * @param requestedMetric 模型传入的指标名或别名
         * @return 受控指标名称；不存在时返回空字符串
         */
        public String resolveMetricName(String requestedMetric) {
            String normalized = normalizeCatalogLookup(requestedMetric);
            if (queries.containsKey(normalized)) {
                return normalized;
            }
            return aliases.getOrDefault(normalized, "");
        }
    }

    /**
     * 规范化指标查询目录，并禁止遗漏服务占位符的全局查询。
     */
    private static Map<String, String> normalizeQueries(Map<String, String> source) {
        Map<String, String> normalized = new LinkedHashMap<>();
        if (source == null) {
            return Map.of();
        }
        source.forEach((key, value) -> {
            String normalizedKey = normalizeCatalogKey(key);
            String query = trim(value);
            if (!query.contains("{{service}}")) {
                throw new IllegalArgumentException("PromQL 模板必须包含 {{service}} 服务占位符：" + key);
            }
            if (query.length() > 4_000) {
                throw new IllegalArgumentException("PromQL 模板不能超过 4000 个字符：" + key);
            }
            if (normalized.put(normalizedKey, query) != null) {
                throw new IllegalArgumentException("Prometheus 指标名称重复：" + normalizedKey);
            }
        });
        return Map.copyOf(normalized);
    }

    /**
     * 规范化指标别名，并验证别名目标存在于受控目录。
     */
    private static Map<String, String> normalizeAliases(Map<String, String> source, Set<String> queryNames) {
        Map<String, String> normalized = new LinkedHashMap<>();
        if (source == null) {
            return Map.of();
        }
        source.forEach((key, value) -> {
            String alias = normalizeCatalogLookup(key);
            String target = normalizeCatalogKey(value);
            if (alias.isBlank() || !queryNames.contains(target)) {
                throw new IllegalArgumentException("Prometheus 指标别名指向了不存在的查询：" + key);
            }
            if (normalized.put(alias, target) != null) {
                throw new IllegalArgumentException("Prometheus 指标别名重复：" + key);
            }
        });
        return Map.copyOf(normalized);
    }

    /**
     * 规范化受控目录中的正式指标名。
     */
    private static String normalizeCatalogKey(String value) {
        String normalized = normalizeCatalogLookup(value);
        if (!CATALOG_KEY.matcher(normalized).matches()) {
            throw new IllegalArgumentException("Prometheus 指标名称必须使用小写字母、数字和下划线：" + value);
        }
        return normalized;
    }

    /**
     * 将常见的空格和连字符写法转换为下划线形式，便于匹配指标别名。
     */
    private static String normalizeCatalogLookup(String value) {
        return value == null
                ? ""
                : value.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }

    /**
     * 验证外部数据源地址只使用 HTTP 或 HTTPS，并且不在地址中携带用户名密码。
     */
    private static void validateHttpUrl(String value, String sourceName) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(sourceName + " 地址不合法", exception);
        }
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getUserInfo() != null) {
            throw new IllegalArgumentException(sourceName + " 地址必须是未携带凭据的 HTTP/HTTPS 地址");
        }
    }

    /**
     * 验证 Prometheus 或 Loki 标签名称，标签值由服务映射提供并在查询时转义。
     */
    private static void validateLabelName(String value, String fieldName) {
        if (!LABEL_NAME.matcher(value).matches()) {
            throw new IllegalArgumentException(fieldName + "不符合标签命名规则");
        }
    }

    /**
     * 限制外部请求超时，避免配置错误导致工具线程长时间占用。
     */
    private static void validateTimeout(Duration timeout, String sourceName) {
        if (timeout == null || timeout.compareTo(Duration.ofMillis(100)) < 0
                || timeout.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalArgumentException(sourceName + " 请求超时必须位于 100 毫秒到 30 秒之间");
        }
    }

    /**
     * 清理模式配置并提供默认值。
     */
    private static String normalizeMode(String mode, String defaultMode) {
        return mode == null || mode.isBlank() ? defaultMode : mode.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 将可空字符串转换为非空的去首尾空白形式。
     */
    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * 检查配置字段是否包含可能破坏 HTTP 头或查询字符串结构的控制字符。
     */
    private static boolean containsControlCharacter(String value) {
        return value != null && value.chars().anyMatch(Character::isISOControl);
    }
}
