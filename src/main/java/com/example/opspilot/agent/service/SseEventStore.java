package com.example.opspilot.agent.service;

import com.example.opspilot.agent.web.AgentStreamEvent;

import java.util.List;
import java.util.UUID;

/**
 * SSE 事件短期状态存储接口。
 *
 * <p>事件只用于断线后的短时间重放，不替代会话消息和审计表等持久化业务数据。</p>
 */
public interface SseEventStore {

    /**
     * 保存一个事件。
     *
     * @param event 待保存事件
     */
    void append(AgentStreamEvent event);

    /**
     * 查询指定序号之后的事件。
     *
     * @param requestId 流式请求标识
     * @param afterSequence 客户端已经收到的最后序号
     * @return 可重放事件
     */
    List<AgentStreamEvent> after(UUID requestId, long afterSequence);

    /**
     * 标记一个流已经结束，并允许实现清理过期状态。
     *
     * @param requestId 流式请求标识
     */
    void complete(UUID requestId);
}
