package com.example.opspilot.agent.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.util.Map;

/**
 * 模型返回的一次工具调用请求。
 *
 * @param id 模型生成的调用标识，用于关联后续 tool 消息
 * @param name 工具名称
 * @param arguments JSON 格式的工具参数
 */
public record AgentToolCall(
        String id,
        String name,
        JsonNode arguments) {

    public AgentToolCall {
        arguments = arguments == null ? JsonNodeFactory.instance.objectNode() : arguments.deepCopy();
    }

    /**
     * 将模型参数转换为普通 Map，供注册中心的 JSON Schema 校验和执行器使用。
     *
     * @param objectMapper JSON 映射器
     * @return 工具参数
     */
    public Map<String, Object> argumentsAsMap(ObjectMapper objectMapper) {
        if (!arguments.isObject()) {
            throw new IllegalArgumentException("工具参数必须是 JSON 对象");
        }
        return objectMapper.convertValue(arguments, objectMapper.getTypeFactory()
                .constructMapType(Map.class, String.class, Object.class));
    }
}
