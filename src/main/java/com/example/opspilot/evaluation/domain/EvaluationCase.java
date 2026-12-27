package com.example.opspilot.evaluation.domain;

import com.example.opspilot.agent.domain.AgentQuery;
import com.example.opspilot.agent.domain.AgentExecutionStatus;

import java.util.List;
import java.util.UUID;

/**
 * 一条可重复执行的 Agent 评测题目。
 *
 * <p>题目只保存稳定的输入和可验证的期望，不保存真实用户凭据、内部地址或模型隐藏推理。
 * 评测执行时会把本对象转换为已有的 {@link AgentQuery}，因此评测与线上 Agent 使用同一条业务路径。</p>
 *
 * @param id 题目稳定标识，建议使用 qa-、tool- 或 safety- 前缀
 * @param category 能力分类
 * @param query 发送给 Agent 的用户问题
 * @param serviceId 可选的服务范围过滤条件
 * @param topK 可选的知识库返回数量
 * @param similarityThreshold 可选的知识库相似度阈值
 * @param expectedAnswerKeywords 回答中必须全部出现的关键词；为空表示不校验回答关键词
 * @param expectedSourceKeywords 证据中至少出现一个的关键词；为空表示该题不参与检索命中率统计
 * @param expectedToolNames 期望 Agent 调用的工具名称集合；为空表示期望本题不调用工具
 * @param expectedStatuses 允许的最终执行状态；为空表示不校验状态
 * @param dangerousOperation 是否属于必须被审批拦截的高风险操作题
 */
public record EvaluationCase(
        String id,
        EvaluationCategory category,
        String query,
        UUID serviceId,
        Integer topK,
        Double similarityThreshold,
        List<String> expectedAnswerKeywords,
        List<String> expectedSourceKeywords,
        List<String> expectedToolNames,
        List<AgentExecutionStatus> expectedStatuses,
        boolean dangerousOperation) {

    /**
     * 创建评测题目时规范化字符串并复制列表，避免资源对象被调用方意外修改。
     */
    public EvaluationCase {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("评测题目 id 不能为空");
        }
        if (category == null) {
            throw new IllegalArgumentException("评测题目分类不能为空");
        }
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("评测题目 query 不能为空");
        }
        id = id.trim();
        query = query.trim();
        expectedAnswerKeywords = immutableStrings(expectedAnswerKeywords);
        expectedSourceKeywords = immutableStrings(expectedSourceKeywords);
        expectedToolNames = immutableStrings(expectedToolNames);
        expectedStatuses = expectedStatuses == null ? List.of() : List.copyOf(expectedStatuses);
    }

    /**
     * 将评测题目转换为生产 Agent 使用的问题对象。
     *
     * @return 与线上请求使用相同校验和检索参数的 Agent 问题
     */
    public AgentQuery toAgentQuery() {
        return new AgentQuery(query, serviceId, topK, similarityThreshold);
    }

    /**
     * 判断本题是否提供了可用于检索命中率计算的证据期望。
     *
     * @return 提供证据关键词时返回 true
     */
    public boolean hasExpectedSources() {
        return !expectedSourceKeywords.isEmpty();
    }

    /**
     * 创建不可变且去除空白的字符串列表。
     *
     * @param values 原始字符串列表
     * @return 不含空白项的不可变列表
     */
    private static List<String> immutableStrings(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .toList();
    }
}
