package com.example.opspilot.agent.service;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/**
 * 只读 Agent 工具的实际执行适配器。
 *
 * <p>需要审批的写工具不直接调用该接口：首次调用由 {@link AgentToolExecutionService} 创建审批任务，
 * 审批通过后的再次调用则转交 {@code ApprovalExecutionService}，从专用的获批执行器注册表中
 * 读取并执行固定参数。该接口只承载不产生外部写入副作用的 Agent 工具。</p>
 */
public interface AgentToolExecutor {

    /**
     * 返回稳定工具名称。
     *
     * @return 工具名称
     */
    String toolName();

    /**
     * 执行已完成注册、参数和权限校验的工具调用。
     *
     * @param context Agent 请求上下文
     * @param arguments 已解析的工具参数
     * @return 可以回传给模型的结构化 JSON 结果
     * @throws Exception 下游调用失败
     */
    JsonNode execute(AgentToolExecutionContext context, Map<String, Object> arguments) throws Exception;
}
