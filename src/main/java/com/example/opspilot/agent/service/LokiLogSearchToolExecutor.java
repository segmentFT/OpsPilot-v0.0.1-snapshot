package com.example.opspilot.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * {@code log.search} 工具在真实 Loki 模式下的执行器。
 *
 * <p>执行器只负责从已经通过工具 JSON Schema 校验的参数中提取服务、关键词和时间范围，
 * 并把当前项目标识传给 Loki 客户端。服务映射、查询转义、超时与响应裁剪均由客户端再次校验，
 * 形成独立于模型输出的第二道防线。</p>
 */
@Component
@ConditionalOnProperty(
        prefix = "opspilot.operational-tools.log",
        name = "mode",
        havingValue = "loki")
public class LokiLogSearchToolExecutor implements AgentToolExecutor {

    private final LokiLogSearchClient client;

    /**
     * 创建 Loki 日志工具执行器。
     *
     * @param client 受控 Loki 查询客户端
     */
    public LokiLogSearchToolExecutor(LokiLogSearchClient client) {
        this.client = client;
    }

    /**
     * 返回工具注册中心使用的稳定名称。
     *
     * @return {@code log.search}
     */
    @Override
    public String toolName() {
        return "log.search";
    }

    /**
     * 在当前项目范围内执行 Loki 日志查询。
     *
     * @param context Agent 工具调用的认证、项目和会话上下文
     * @param arguments 已通过注册中心 Schema 校验的参数
     * @return 可回传给模型的有限日志摘要
     */
    @Override
    public JsonNode execute(AgentToolExecutionContext context, Map<String, Object> arguments) {
        return client.search(
                context.projectId(),
                String.valueOf(arguments.get("service")),
                String.valueOf(arguments.get("keyword")),
                integerArgument(arguments.get("minutes")));
    }

    /**
     * 将可选的分钟参数转换为整数，空值由客户端采用默认时间窗口。
     */
    private Integer integerArgument(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }
}
