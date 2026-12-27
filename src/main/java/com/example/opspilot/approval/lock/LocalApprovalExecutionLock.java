package com.example.opspilot.approval.lock;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 测试和单节点开发环境使用的进程内审批执行锁。
 *
 * <p>该实现不能协调多个应用实例，只用于无需 Redis 的自动化测试。生产配置必须使用 Redis 模式。</p>
 */
@Component
@ConditionalOnProperty(prefix = "opspilot.approval", name = "lock-mode", havingValue = "local")
public class LocalApprovalExecutionLock implements ApprovalExecutionLock {

    private final ConcurrentMap<UUID, LockEntry> locks = new ConcurrentHashMap<>();

    /**
     * 原子创建或替换已经过期的进程内锁。
     *
     * @param approvalTaskId 审批任务唯一标识
     * @param ttl 锁自动失效时间
     * @return 获取成功时返回随机令牌
     */
    @Override
    public Optional<String> tryAcquire(UUID approvalTaskId, Duration ttl) {
        Instant now = Instant.now();
        LockEntry candidate = new LockEntry(UUID.randomUUID().toString(), now.plus(ttl));
        LockEntry result = locks.compute(approvalTaskId, (id, existing) ->
                existing == null || !existing.expiresAt().isAfter(now) ? candidate : existing);
        return result == candidate ? Optional.of(candidate.token()) : Optional.empty();
    }

    /**
     * 仅在令牌匹配时删除进程内锁。
     *
     * @param approvalTaskId 审批任务唯一标识
     * @param token 获取锁时返回的随机令牌
     */
    @Override
    public void release(UUID approvalTaskId, String token) {
        locks.computeIfPresent(approvalTaskId, (id, existing) ->
                existing.token().equals(token) ? null : existing);
    }

    /**
     * 进程内锁的持有者令牌和过期时间。
     *
     * @param token 随机持有者令牌
     * @param expiresAt 锁失效时间
     */
    private record LockEntry(String token, Instant expiresAt) {
    }
}
