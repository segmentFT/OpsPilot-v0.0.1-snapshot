package com.example.opspilot.agent.config;

import com.example.opspilot.agent.service.LokiLogSearchClient;
import com.example.opspilot.agent.service.PrometheusMetricQueryClient;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;

/**
 * 实时日志和监控工具的基础设施配置入口。
 *
 * <p>只有显式启用 Loki 或 Prometheus 模式时才创建对应 HTTP 客户端，默认本地模式不会尝试
 * 建立任何外部连接。两个客户端分别使用自己的基础地址、认证头和超时，避免共享可变客户端配置。</p>
 */
@Configuration
@EnableConfigurationProperties(OperationalToolsProperties.class)
public class OperationalToolsConfiguration {

    /**
     * 创建 Loki HTTP 查询客户端。
     *
     * @param properties 实时运维工具配置
     * @param telemetry 统一指标与链路组件
     * @return 只允许执行受控日志查询的 Loki 客户端
     */
    @Bean
    @ConditionalOnProperty(
            prefix = "opspilot.operational-tools.log",
            name = "mode",
            havingValue = "loki")
    public LokiLogSearchClient lokiLogSearchClient(
            OperationalToolsProperties properties,
            OpsPilotTelemetry telemetry,
            ObjectMapper objectMapper) {
        OperationalToolsProperties.LogSource source = properties.log();
        RestClient client = createClient(
                source.baseUrl(), source.bearerToken(), source.timeout());
        return new LokiLogSearchClient(
                client, source, properties, telemetry, Clock.systemUTC(), objectMapper);
    }

    /**
     * 创建 Prometheus 区间查询客户端。
     *
     * @param properties 实时运维工具配置
     * @param telemetry 统一指标与链路组件
     * @return 只允许执行指标目录中 PromQL 模板的 Prometheus 客户端
     */
    @Bean
    @ConditionalOnProperty(
            prefix = "opspilot.operational-tools.metric",
            name = "mode",
            havingValue = "prometheus")
    public PrometheusMetricQueryClient prometheusMetricQueryClient(
            OperationalToolsProperties properties,
            OpsPilotTelemetry telemetry,
            ObjectMapper objectMapper) {
        OperationalToolsProperties.MetricSource source = properties.metric();
        RestClient client = createClient(
                source.baseUrl(), source.bearerToken(), source.timeout());
        return new PrometheusMetricQueryClient(
                client, source, properties, telemetry, Clock.systemUTC(), objectMapper);
    }

    /**
     * 为单个外部数据源创建带连接、读取超时和可选 Bearer Token 的同步客户端。
     *
     * <p>认证令牌只进入默认请求头。代码不会输出客户端配置对象，防止令牌意外出现在日志中。</p>
     *
     * @param baseUrl 外部数据源基础地址
     * @param bearerToken 可选访问令牌
     * @param timeout 连接和读取超时
     * @return 独立的 RestClient
     */
    private RestClient createClient(String baseUrl, String bearerToken, Duration timeout) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(timeout);
        requestFactory.setReadTimeout(timeout);
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory);
        if (bearerToken != null && !bearerToken.isBlank()) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken);
        }
        return builder.build();
    }
}
