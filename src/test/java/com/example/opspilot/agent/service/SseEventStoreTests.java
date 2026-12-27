package com.example.opspilot.agent.service;

import com.example.opspilot.agent.web.AgentStreamEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SSE 事件短期存储测试。
 */
class SseEventStoreTests {

    /**
     * 验证事件可以按客户端最后序号进行增量重放。
     */
    @Test
    void replaysEventsAfterSequence() {
        InMemorySseEventStore store = new InMemorySseEventStore();
        UUID requestId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        store.append(new AgentStreamEvent("started", requestId, conversationId, 1,
                "开始", Instant.now()));
        store.append(new AgentStreamEvent("answer", requestId, conversationId, 2,
                "回答", Instant.now()));

        List<AgentStreamEvent> events = store.after(requestId, 1);

        assertThat(events).extracting(AgentStreamEvent::sequence).containsExactly(2L);
    }
}
