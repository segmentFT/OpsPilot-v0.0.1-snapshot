package com.example.opspilot.agent.service;

import com.example.opspilot.agent.domain.AgentPrompt;
import com.example.opspilot.agent.domain.AgentChatRequest;

import java.util.function.Consumer;

/**
 * Agent 模型交互抽象。
 *
 * <p>编排器只依赖该接口，因此可以在测试中使用模拟实现，也可以在不改变业务流程的情况下
 * 替换 OpenAI 兼容服务、本地模型或其他模型网关。</p>
 */
public interface AgentChatService {

    /**
     * 根据已经组装好的系统提示词和用户提示词生成回答。
     *
     * @param prompt 本次调用的问题、证据和提示词
     * @return 模型或本地兜底生成的回答
     */
    AgentChatResult complete(AgentPrompt prompt);

    /**
     * 根据完整消息历史和工具目录调用模型。
     *
     * <p>默认实现保持旧版客户端兼容；支持工具调用的模型客户端应覆盖该方法。</p>
     *
     * @param request 模型消息和工具目录
     * @return 模型回答或工具调用请求
     */
    default AgentChatResult complete(AgentChatRequest request) {
        return complete(request.prompt());
    }

    /**
     * 以增量片段形式生成回答。
     *
     * <p>模型客户端支持真正流式输出时由实现逐片调用回调；不支持流式输出的实现可以退化为一次性
     * 完成后按文本片段回调，从而保持上层会话接口稳定。</p>
     *
     * @param prompt 本次调用的问题、证据和提示词
     * @param onDelta 回答片段回调
     * @return 最终完整回答结果
     */
    default AgentChatResult stream(AgentPrompt prompt, Consumer<String> onDelta) {
        AgentChatResult result = complete(prompt);
        if (result.content() != null && !result.content().isEmpty()) {
            onDelta.accept(result.content());
        }
        return result;
    }

    /**
     * 流式调用完整消息历史和工具目录。
     *
     * @param request 模型消息和工具目录
     * @param onDelta 最终回答文本片段回调
     * @return 模型回答或工具调用请求
     */
    default AgentChatResult stream(AgentChatRequest request, Consumer<String> onDelta) {
        return complete(request);
    }
}
