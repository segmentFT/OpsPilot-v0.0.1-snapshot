package com.example.opspilot.agent.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Agent 编排服务返回的内部执行结果。
 *
 * @param requestId 本次编排请求唯一标识
 * @param projectId 所属项目唯一标识
 * @param query 实际执行的问题文本
 * @param status 执行状态
 * @param answer 最终回答，不包含模型内部思维链
 * @param model 实际使用的模型或本地兜底标识
 * @param fallbackUsed 是否使用了本地兜底逻辑
 * @param sources 回答引用的知识库证据
 * @param executionSteps 可向用户展示的高层执行步骤
 * @param createdAt 结果生成时间
 * @param promptTokens 模型输入令牌数；本地兜底或模型未返回用量时为空
 * @param completionTokens 模型输出令牌数；本地兜底或模型未返回用量时为空
 * @param totalTokens 模型本次调用的总令牌数；模型未返回用量时为空
 */
public record AgentExecutionResult(
        UUID requestId,
        UUID projectId,
        String query,
        AgentExecutionStatus status,
        String answer,
        String model,
        boolean fallbackUsed,
        List<AgentSource> sources,
        List<String> executionSteps,
        Instant createdAt,
        Integer promptTokens,
        Integer completionTokens,
        Integer totalTokens) {

    /**
     * 创建结果时复制列表，避免调用方在返回后修改执行记录。
     */
    public AgentExecutionResult {
        sources = sources == null ? List.of() : List.copyOf(sources);
        executionSteps = executionSteps == null ? List.of() : List.copyOf(executionSteps);
    }

    /**
     * 兼容步骤五至步骤九已经存在的调用方。
     *
     * <p>步骤十需要统计模型令牌用量，但已有控制器适配器和单元测试只关心回答与执行步骤。
     * 该重载让旧代码继续使用原来的十参数构造方式，同时把新增用量字段设为空。</p>
     *
     * @param requestId 本次编排请求唯一标识
     * @param projectId 所属项目唯一标识
     * @param query 实际执行的问题文本
     * @param status 执行状态
     * @param answer 最终回答
     * @param model 使用的模型或本地兜底标识
     * @param fallbackUsed 是否使用本地兜底逻辑
     * @param sources 回答引用的知识库证据
     * @param executionSteps 可向用户展示的高层执行步骤
     * @param createdAt 结果生成时间
     */
    public AgentExecutionResult(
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
        this(requestId, projectId, query, status, answer, model, fallbackUsed,
                sources, executionSteps, createdAt, null, null, null);
    }
}
