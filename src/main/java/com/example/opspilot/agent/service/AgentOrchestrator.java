package com.example.opspilot.agent.service;

import com.example.opspilot.agent.domain.AgentExecutionResult;
import com.example.opspilot.agent.domain.AgentQuery;
import org.springframework.security.core.Authentication;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * Agent 故障分析编排入口。
 */
public interface AgentOrchestrator {

    /**
     * 在项目范围内执行一次故障分析。
     *
     * @param projectId 项目唯一标识
     * @param query 用户问题和检索参数
     * @return 包含回答、引用和高层执行步骤的结果
     */
    AgentExecutionResult execute(UUID projectId, AgentQuery query);

    /**
     * 在带认证上下文的请求中执行 Agent，使工具权限和审批任务可以绑定到当前用户。
     */
    default AgentExecutionResult execute(
            Authentication authentication,
            UUID projectId,
            AgentQuery query) {
        return execute(projectId, query);
    }

    /**
     * 执行带会话上下文的 Agent 请求。
     */
    default AgentExecutionResult execute(
            Authentication authentication,
            UUID projectId,
            AgentQuery query,
            UUID conversationId) {
        return execute(authentication, projectId, query);
    }

    /**
     * 执行一次支持增量回答片段回调的 Agent 请求。
     *
     * @param projectId 项目标识
     * @param query Agent 问题和检索参数
     * @param onDelta 回答片段回调
     * @return 包含完整回答和引用的执行结果
     */
    default AgentExecutionResult executeStreaming(
            UUID projectId,
            AgentQuery query,
            Consumer<String> onDelta) {
        AgentExecutionResult result = execute(projectId, query);
        if (result.answer() != null && !result.answer().isEmpty()) {
            onDelta.accept(result.answer());
        }
        return result;
    }

    /**
     * 执行带认证上下文和会话标识的流式 Agent 请求。
     */
    default AgentExecutionResult executeStreaming(
            Authentication authentication,
            UUID projectId,
            AgentQuery query,
            Consumer<String> onDelta) {
        return executeStreaming(authentication, projectId, query, null, onDelta);
    }

    /**
     * 执行带认证上下文和会话标识的流式 Agent 请求。
     */
    default AgentExecutionResult executeStreaming(
            Authentication authentication,
            UUID projectId,
            AgentQuery query,
            UUID conversationId,
            Consumer<String> onDelta) {
        return executeStreaming(projectId, query, onDelta);
    }
}
