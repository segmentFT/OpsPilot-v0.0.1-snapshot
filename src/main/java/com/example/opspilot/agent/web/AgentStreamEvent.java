package com.example.opspilot.agent.web;

import java.time.Instant;
import java.util.UUID;

/**
 * Agent SSE 流中的一个可审计事件。
 *
 * <p>事件只描述执行阶段和最终回答片段，不包含模型内部思维链。客户端可以根据 sequence
 * 字段恢复事件顺序，并在 completed 事件中获得完整响应。</p>
 *
 * @param type 事件类型，例如 started、progress、answer、completed、error
 * @param requestId 本次流式请求标识
 * @param conversationId 对应会话标识
 * @param sequence 事件顺序号
 * @param data 事件数据
 * @param createdAt 事件生成时间
 */
public record AgentStreamEvent(
        String type,
        UUID requestId,
        UUID conversationId,
        long sequence,
        Object data,
        Instant createdAt) {
}
