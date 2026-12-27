package com.example.opspilot.approval.lock;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * 获批工具执行前使用的跨线程或跨节点互斥锁。
 *
 * <p>数据库状态条件更新是最终幂等屏障，执行锁用于减少多个节点同时争抢同一任务造成的下游压力。
 * 生产环境实现使用 Redis，测试环境可以使用进程内实现。</p>
 */
public interface ApprovalExecutionLock {

    /**
     * 尝试为指定审批任务获取执行锁。
     *
     * @param approvalTaskId 审批任务唯一标识
     * @param ttl 锁自动失效时间
     * @return 获取成功时返回只能由持有者释放的随机令牌
     */
    Optional<String> tryAcquire(UUID approvalTaskId, Duration ttl);

    /**
     * 使用持有者令牌释放执行锁。
     *
     * @param approvalTaskId 审批任务唯一标识
     * @param token 获取锁时返回的随机令牌
     */
    void release(UUID approvalTaskId, String token);
}
