package com.example.opspilot.agent.service;

import com.example.opspilot.agent.web.AgentStreamEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 基于 Redis 列表的 SSE 事件短期存储。
 *
 * <p>每个流请求对应一个 Redis 列表，列表元素是完整事件 JSON。通过 TTL 自动清理断线重连状态，
 * 不把 Redis 当作会话或审计的唯一数据源。</p>
 */
@Component
@ConditionalOnProperty(prefix = "opspilot.agent.streaming", name = "state-store", havingValue = "redis")
public class RedisSseEventStore implements SseEventStore {

    private static final String KEY_PREFIX = "opspilot:agent:stream:";
    private static final Duration RETENTION = Duration.ofMinutes(10);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    /**
     * 创建 Redis SSE 状态存储。
     *
     * @param redisTemplate Redis 字符串模板
     * @param objectMapper JSON 映射器
     */
    public RedisSseEventStore(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 将事件追加到 Redis 列表。
     *
     * @param event 待保存事件
     */
    @Override
    public void append(AgentStreamEvent event) {
        try {
            String key = key(event.requestId());
            redisTemplate.opsForList().rightPush(key, objectMapper.writeValueAsString(event));
            redisTemplate.expire(key, RETENTION);
        } catch (Exception exception) {
            throw new IllegalStateException("SSE 状态保存失败", exception);
        }
    }

    /**
     * 读取并过滤指定序号之后的事件。
     *
     * @param requestId 流式请求标识
     * @param afterSequence 最后已接收序号
     * @return 可重放事件列表
     */
    @Override
    public List<AgentStreamEvent> after(UUID requestId, long afterSequence) {
        List<String> values = redisTemplate.opsForList().range(key(requestId), 0, -1);
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<AgentStreamEvent> events = new ArrayList<>();
        for (String value : values) {
            try {
                AgentStreamEvent event = objectMapper.readValue(value, AgentStreamEvent.class);
                if (event.sequence() > afterSequence) {
                    events.add(event);
                }
            } catch (JsonProcessingException exception) {
                throw new IllegalStateException("SSE 状态解析失败", exception);
            }
        }
        return events;
    }

    /**
     * 刷新结束流的 TTL，保留事件用于短时间重连。
     *
     * @param requestId 流式请求标识
     */
    @Override
    public void complete(UUID requestId) {
        redisTemplate.expire(key(requestId), RETENTION);
    }

    /**
     * 构造流请求对应的 Redis 键。
     *
     * @param requestId 流式请求标识
     * @return Redis 键
     */
    private String key(UUID requestId) {
        return KEY_PREFIX + requestId;
    }
}
