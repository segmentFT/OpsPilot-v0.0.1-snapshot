package com.example.opspilot.approval.execution;

import com.example.opspilot.approval.domain.ApprovalTask;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * 一个可以执行已获批准写工具的适配器。
 *
 * <p>实现必须使用审批任务标识或幂等键与下游系统交互，使网络超时、进程崩溃或人工重试不会
 * 重复产生副作用。实现只能使用审批任务中保存的参数，不能接受新的执行参数。</p>
 */
public interface ApprovedToolExecutor {

    /**
     * 返回该执行器负责的工具稳定名称。
     *
     * @return 与工具注册中心完全一致的名称
     */
    String toolName();

    /**
     * 执行已经通过审批和契约复核的工具操作。
     *
     * @param task 已领取执行租约的审批任务
     * @return 可以安全保存和展示的结构化执行结果
     * @throws Exception 下游调用、数据写入或结果解析失败时抛出
     */
    JsonNode execute(ApprovalTask task) throws Exception;
}
