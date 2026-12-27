package com.example.opspilot.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 本地开发环境的日志工具适配器。
 *
 * <p>项目没有绑定具体日志平台时返回结构化的“无实时数据”结果，避免模型把模拟数据误认为线上日志。
 * 生产环境可以用同名工具替换为 Elasticsearch、Loki 或其他日志平台适配器。</p>
 */
@Component
@ConditionalOnProperty(
        prefix = "opspilot.operational-tools.log",
        name = "mode",
        havingValue = "local",
        matchIfMissing = true)
public class LocalLogSearchToolExecutor implements AgentToolExecutor {

    private final ObjectMapper objectMapper;

    public LocalLogSearchToolExecutor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String toolName() {
        return "log.search";
    }

    @Override
    public JsonNode execute(AgentToolExecutionContext context, Map<String, Object> arguments) {
        return objectMapper.createObjectNode()
                .put("status", "NO_LIVE_DATA")
                .put("service", String.valueOf(arguments.get("service")))
                .put("keyword", String.valueOf(arguments.get("keyword")))
                .put("minutes", arguments.get("minutes") == null ? 60 : ((Number) arguments.get("minutes")).intValue())
                .put("message", "当前部署未连接实时日志平台，不能据此确认线上日志事实");
    }
}
