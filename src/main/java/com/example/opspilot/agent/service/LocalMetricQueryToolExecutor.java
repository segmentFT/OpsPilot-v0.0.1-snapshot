package com.example.opspilot.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 本地开发环境的监控工具适配器。
 */
@Component
@ConditionalOnProperty(
        prefix = "opspilot.operational-tools.metric",
        name = "mode",
        havingValue = "local",
        matchIfMissing = true)
public class LocalMetricQueryToolExecutor implements AgentToolExecutor {

    private final ObjectMapper objectMapper;

    public LocalMetricQueryToolExecutor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String toolName() {
        return "metric.query";
    }

    @Override
    public JsonNode execute(AgentToolExecutionContext context, Map<String, Object> arguments) {
        return objectMapper.createObjectNode()
                .put("status", "NO_LIVE_DATA")
                .put("service", String.valueOf(arguments.get("service")))
                .put("metric", String.valueOf(arguments.get("metric")))
                .put("minutes", arguments.get("minutes") == null ? 60 : ((Number) arguments.get("minutes")).intValue())
                .put("message", "当前部署未连接实时监控平台，不能据此确认线上指标事实");
    }
}
