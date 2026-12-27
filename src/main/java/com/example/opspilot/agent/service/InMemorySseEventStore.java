package com.example.opspilot.agent.service;

import com.example.opspilot.agent.web.AgentStreamEvent;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 基于内存的 SSE 事件短期存储。
 *
 * <p>本实现适合单节点开发环境；生产多节点部署时可以通过配置切换到 Redis 实现。</p>
 */
@Component
@ConditionalOnProperty(
        prefix = "opspilot.agent.streaming",
        name = "state-store",
        havingValue = "memory",
        matchIfMissing = true)
public class InMemorySseEventStore implements SseEventStore {

    private static final Duration RETENTION = Duration.ofMinutes(10);

    private final ConcurrentHashMap<UUID, StreamState> states = new ConcurrentHashMap<>();

    /**
     * 保存事件并刷新流状态的过期时间。
     *
     * @param event 待保存事件
     */
    @Override
    public void append(AgentStreamEvent event) {
        StreamState state = states.computeIfAbsent(event.requestId(), ignored -> new StreamState());
        synchronized (state) {
            state.events.add(event);
            state.expiresAt = Instant.now().plus(RETENTION);
        }
    }

    /**
     * 读取指定序号之后的事件。
     *
     * @param requestId 流式请求标识
     * @param afterSequence 最后已接收序号
     * @return 事件副本
     */
    @Override
    public List<AgentStreamEvent> after(UUID requestId, long afterSequence) {
        StreamState state = states.get(requestId);
        if (state == null) {
            return List.of();
        }
        synchronized (state) {
            if (state.expiresAt.isBefore(Instant.now())) {
                states.remove(requestId, state);
                return List.of();
            }
            return state.events.stream()
                    .filter(event -> event.sequence() > afterSequence)
                    .toList();
        }
    }

    /**
     * 标记流结束并保留事件供短时间重连。
     *
     * @param requestId 流式请求标识
     */
    @Override
    public void complete(UUID requestId) {
        StreamState state = states.get(requestId);
        if (state != null) {
            synchronized (state) {
                state.completed = true;
                state.expiresAt = Instant.now().plus(RETENTION);
            }
        }
    }

    /**
     * 一个流请求的事件集合和过期状态。
     */
    private static final class StreamState {
        private final List<AgentStreamEvent> events = new ArrayList<>();
        private boolean completed;
        private Instant expiresAt = Instant.now().plus(RETENTION);
    }
}
