package com.example.opspilot.approval.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 高风险操作审批流程的集中配置。
 *
 * <p>配置控制审批有效期、Redis 执行锁时长、数据库执行租约以及是否允许申请人自我审批。
 * 锁和租约都必须覆盖正常工具执行时间，以降低节点并发或故障恢复时的重复执行风险。</p>
 *
 * @param taskValidity 新审批任务允许等待决策和执行的最长时间
 * @param executionLockTtl Redis 分布式锁自动释放时间
 * @param executionLease 数据库执行领取租约时间
 * @param allowSelfApproval 是否允许申请人审批自己发起的高风险操作
 */
@ConfigurationProperties(prefix = "opspilot.approval")
public record ApprovalProperties(
        Duration taskValidity,
        Duration executionLockTtl,
        Duration executionLease,
        boolean allowSelfApproval) {

    /**
     * 校验审批配置的时间边界和相互关系。
     *
     * @throws IllegalArgumentException 任一持续时间为空、非正数或执行租约长于 Redis 锁时抛出
     */
    public ApprovalProperties {
        requirePositive(taskValidity, "审批任务有效期必须大于 0");
        requirePositive(executionLockTtl, "审批执行锁时长必须大于 0");
        requirePositive(executionLease, "审批执行租约时长必须大于 0");
        if (executionLease.compareTo(executionLockTtl) > 0) {
            throw new IllegalArgumentException("审批执行租约不能长于 Redis 执行锁时长");
        }
    }

    /**
     * 校验持续时间必须存在且为正数。
     *
     * @param value 待校验持续时间
     * @param message 校验失败时使用的中文说明
     * @throws IllegalArgumentException 持续时间为空、为零或为负数时抛出
     */
    private static void requirePositive(Duration value, String message) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(message);
        }
    }
}
