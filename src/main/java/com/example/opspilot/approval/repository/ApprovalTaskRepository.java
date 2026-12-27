package com.example.opspilot.approval.repository;

import com.example.opspilot.approval.domain.ApprovalStatus;
import com.example.opspilot.approval.domain.ApprovalTask;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 审批任务持久化接口。
 *
 * <p>状态修改方法全部使用数据库条件更新实现比较并交换，多个应用节点同时审批或执行时，
 * 只有一个节点能够完成合法状态转换。</p>
 */
public interface ApprovalTaskRepository {

    /**
     * 插入新的审批任务。
     *
     * @param task 待保存任务
     */
    void insert(ApprovalTask task);

    /**
     * 按任务标识查询审批快照。
     *
     * @param id 审批任务唯一标识
     * @return 任务存在时返回快照
     */
    Optional<ApprovalTask> findById(UUID id);

    /**
     * 按业务幂等范围查询已有任务。
     *
     * @param projectId 项目标识
     * @param requesterId 申请人标识
     * @param toolName 工具稳定名称
     * @param idempotencyKey 调用方幂等键
     * @return 已有审批任务
     */
    Optional<ApprovalTask> findByIdempotencyKey(
            UUID projectId,
            UUID requesterId,
            String toolName,
            String idempotencyKey);

    /**
     * 查询当前申请人在 Agent 中可以继续使用的已审批任务。
     *
     * <p>查询结果只包含申请人自己的任务，避免把一个用户获得的高风险操作授权泄露给
     * 项目中的其他 Agent 调用者。已批准、执行失败可重试和已执行可幂等重放的任务都会
     * 返回；尚未过期的任务需要满足有效期约束，已执行任务则始终允许返回原结果。</p>
     *
     * @param projectId 项目标识
     * @param requesterId Agent 当前用户标识
     * @param now 当前时间
     * @return 当前用户可见的审批任务
     */
    List<ApprovalTask> findAgentVisibleByProjectAndRequester(
            UUID projectId,
            UUID requesterId,
            Instant now);

    /**
     * 按工具名称和审批参数指纹查找 Agent 可以执行的审批任务。
     *
     * <p>Agent 重新发起调用时必须提交与审批时完全一致的参数。仓储层使用指纹精确匹配，
     * 不能通过只匹配工具名称的方式把一次审批扩大成任意参数写权限。</p>
     *
     * @param projectId 项目标识
     * @param requesterId Agent 当前用户标识
     * @param toolName 工具稳定名称
     * @param requestHash 工具名称和参数的指纹
     * @param now 当前时间
     * @return 匹配到的审批任务
     */
    Optional<ApprovalTask> findAgentExecutable(
            UUID projectId,
            UUID requesterId,
            String toolName,
            String requestHash,
            Instant now);

    /**
     * 查询项目最近创建的审批任务。
     *
     * @param projectId 项目标识
     * @param limit 最大返回数量
     * @return 按创建时间倒序排列的任务列表
     */
    List<ApprovalTask> findRecentByProject(UUID projectId, int limit);

    /**
     * 将仍处于可等待状态的过期任务原子更新为已过期。
     *
     * @param id 审批任务标识
     * @param now 当前时间
     * @return 实际更新行数
     */
    int markExpired(UUID id, Instant now);

    /**
     * 对等待审批的任务做出批准或拒绝决定。
     *
     * @param id 审批任务标识
     * @param status 目标状态，只允许批准或拒绝
     * @param decisionBy 决策人标识
     * @param reason 决策理由
     * @param now 决策时间
     * @return 实际更新行数
     */
    int decide(UUID id, ApprovalStatus status, UUID decisionBy, String reason, Instant now);

    /**
     * 原子领取一个已批准或可重试的任务，并建立数据库执行租约。
     *
     * @param id 审批任务标识
     * @param now 当前时间
     * @param leaseUntil 执行租约截止时间
     * @return 成功领取时返回 1，否则返回 0
     */
    int claimExecution(UUID id, Instant now, Instant leaseUntil);

    /**
     * 将执行中的任务标记为成功，并保存结构化结果。
     *
     * @param id 审批任务标识
     * @param result 工具执行结果
     * @param now 完成时间
     * @return 实际更新行数
     */
    int markExecuted(UUID id, JsonNode result, Instant now);

    /**
     * 将执行中的任务标记为失败，以便在有效期内安全重试。
     *
     * @param id 审批任务标识
     * @param failure 安全失败摘要
     * @param now 失败时间
     * @return 实际更新行数
     */
    int markExecutionFailed(UUID id, String failure, Instant now);
}
