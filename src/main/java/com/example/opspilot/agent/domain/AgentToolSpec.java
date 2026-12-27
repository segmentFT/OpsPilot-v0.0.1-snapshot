package com.example.opspilot.agent.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

/**
 * 暴露给模型的一个函数工具定义。
 *
 * @param name 工具稳定名称
 * @param description 工具用途和边界说明
 * @param parameters 工具输入 JSON Schema
 */
public record AgentToolSpec(
        String name,
        String description,
        JsonNode parameters) {

    public AgentToolSpec {
        parameters = parameters == null ? JsonNodeFactory.instance.objectNode() : parameters.deepCopy();
    }
}
