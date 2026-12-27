package com.example.opspilot.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * {@code metric.query} 工具在真实 Prometheus 模式下的执行器。
 *
 * <p>模型只能提交服务别名、指标目录名称和时间窗口。执行器不接收 PromQL，实际查询模板由
 * 服务端配置维护，并在 Prometheus 客户端中与项目服务映射安全组合。</p>
 */
@Component
@ConditionalOnProperty(
        prefix = "opspilot.operational-tools.metric",
        name = "mode",
        havingValue = "prometheus")
public class PrometheusMetricQueryToolExecutor implements AgentToolExecutor {

    private final PrometheusMetricQueryClient client;

    /**
     * 创建 Prometheus 指标工具执行器。
     *
     * @param client 受控 Prometheus 查询客户端
     */
    public PrometheusMetricQueryToolExecutor(PrometheusMetricQueryClient client) {
        this.client = client;
    }

    /**
     * 返回工具注册中心使用的稳定名称。
     *
     * @return {@code metric.query}
     */
    @Override
    public String toolName() {
        return "metric.query";
    }

    /**
     * 在当前项目范围内执行受控 Prometheus 区间查询。
     *
     * @param context Agent 工具调用上下文
     * @param arguments 已通过 JSON Schema 校验的工具参数
     * @return 可回传给模型的有限时序摘要
     */
    @Override
    public JsonNode execute(AgentToolExecutionContext context, Map<String, Object> arguments) {
        return client.query(
                context.projectId(),
                String.valueOf(arguments.get("service")),
                String.valueOf(arguments.get("metric")),
                integerArgument(arguments.get("minutes")));
    }

    /**
     * 将可选分钟参数转换为整数。
     */
    private Integer integerArgument(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }
}
