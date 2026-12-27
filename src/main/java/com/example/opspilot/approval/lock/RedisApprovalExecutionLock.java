package com.example.opspilot.approval.lock;

import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 使用 Redis SET NX 实现的审批执行分布式锁。
 *
 * <p>锁值为每次获取生成的随机令牌，释放时通过 Lua 脚本原子比较并删除，避免旧执行节点误删
 * 新节点在锁过期后重新获得的锁。Redis 故障时采用失败关闭策略，不继续执行有副作用的工具。</p>
 */
@Component
@ConditionalOnProperty(prefix = "opspilot.approval", name = "lock-mode", havingValue = "redis", matchIfMissing = true)
public class RedisApprovalExecutionLock implements ApprovalExecutionLock {

    private static final String KEY_PREFIX = "opspilot:approval:execution:";
    private static final Logger log = LoggerFactory.getLogger(RedisApprovalExecutionLock.class);
    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then "
                    + "return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    private final StringRedisTemplate redisTemplate;

    /**
     * 创建 Redis 审批执行锁。
     *
     * @param redisTemplate Spring Data Redis 字符串操作入口
     */
    public RedisApprovalExecutionLock(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 使用带过期时间的 SET NX 尝试获取分布式锁。
     *
     * @param approvalTaskId 审批任务唯一标识
     * @param ttl 锁自动失效时间
     * @return 获取成功时返回随机持有者令牌
     * @throws BusinessException Redis 不可用时抛出，防止写工具失去互斥保护后继续执行
     */
    @Override
    public Optional<String> tryAcquire(UUID approvalTaskId, Duration ttl) {
        String token = UUID.randomUUID().toString();
        try {
            Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key(approvalTaskId), token, ttl);
            return Boolean.TRUE.equals(acquired) ? Optional.of(token) : Optional.empty();
        } catch (DataAccessException exception) {
            throw new BusinessException(ErrorCode.APPROVAL_LOCK_UNAVAILABLE);
        }
    }

    /**
     * 仅在 Redis 中保存的值仍等于持有者令牌时删除锁。
     *
     * @param approvalTaskId 审批任务唯一标识
     * @param token 获取锁时返回的随机令牌
     */
    @Override
    public void release(UUID approvalTaskId, String token) {
        try {
            redisTemplate.execute(RELEASE_SCRIPT, List.of(key(approvalTaskId)), token);
        } catch (DataAccessException exception) {
            // 写操作此时已经结束，释放失败不能覆盖真实执行结果；锁会由 Redis TTL 自动清理。
            log.warn("审批执行锁释放失败，将等待 TTL 自动清理，任务标识：{}", approvalTaskId, exception);
        }
    }

    /**
     * 构造审批任务对应的 Redis 锁键。
     *
     * @param approvalTaskId 审批任务唯一标识
     * @return 带固定命名空间的锁键
     */
    private String key(UUID approvalTaskId) {
        return KEY_PREFIX + approvalTaskId;
    }
}
