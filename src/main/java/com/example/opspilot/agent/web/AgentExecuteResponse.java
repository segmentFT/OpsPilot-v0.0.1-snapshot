package com.example.opspilot.agent.web;

import com.example.opspilot.agent.domain.AgentExecutionResult;
import com.example.opspilot.agent.domain.AgentExecutionStatus;
import com.example.opspilot.agent.domain.AgentSource;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Agent 故障分析接口响应。
 *
 * @param requestId 本次请求唯一标识
 * @param conversationId 对应会话标识
 * @param projectId 所属项目唯一标识
 * @param query 实际执行的问题
 * @param status 执行状态
 * @param answer 回答正文
 * @param model 使用的模型或本地兜底标识
 * @param fallbackUsed 是否使用了本地兜底
 * @param sources 回答引用的知识库证据
 * @param executionSteps 可审计的高层执行步骤
 * @param createdAt 生成时间
 */
public record AgentExecuteResponse(
        UUID requestId,
        UUID conversationId,
        UUID projectId,
        String query,
        AgentExecutionStatus status,
        String answer,
        String model,
        boolean fallbackUsed,
        List<AgentSource> sources,
        List<String> executionSteps,
        Instant createdAt) {

    /**
     * 保留步骤五原有构造方式，供不需要会话标识的内部测试或适配器使用。
     *
     * @param requestId 请求标识
     * @param projectId 项目标识
     * @param query 实际问题
     * @param status 执行状态
     * @param answer 回答正文
     * @param model 模型标识
     * @param fallbackUsed 是否使用本地兜底
     * @param sources 引用证据
     * @param executionSteps 执行步骤
     * @param createdAt 创建时间
     */
    public AgentExecuteResponse(
            UUID requestId,
            UUID projectId,
            String query,
            AgentExecutionStatus status,
            String answer,
            String model,
            boolean fallbackUsed,
            List<AgentSource> sources,
            List<String> executionSteps,
            Instant createdAt) {
        this(requestId, null, projectId, query, status, answer, model, fallbackUsed,
                sources, executionSteps, createdAt);
    }

    /**
     * 将应用层执行结果转换为 API 响应。
     *
     * @param result Agent 编排执行结果
     * @return 面向客户端的响应对象
     */
    public static AgentExecuteResponse from(AgentExecutionResult result) {
        return from(result, null);
    }

    /**
     * 将应用层结果转换为带会话标识的 API 响应。
     *
     * @param result Agent 编排执行结果
     * @param conversationId 对应会话标识
     * @return 面向客户端的响应对象
     */
    public static AgentExecuteResponse from(AgentExecutionResult result, UUID conversationId) {
        return new AgentExecuteResponse(
                result.requestId(),
                conversationId,
                result.projectId(),
                result.query(),
                result.status(),
                result.answer(),
                result.model(),
                result.fallbackUsed(),
                result.sources(),
                result.executionSteps(),
                result.createdAt());
    }
}
