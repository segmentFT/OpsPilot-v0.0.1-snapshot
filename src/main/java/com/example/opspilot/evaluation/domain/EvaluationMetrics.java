package com.example.opspilot.evaluation.domain;

import java.math.BigDecimal;
import java.util.List;

/**
 * 一次评测运行的聚合指标。
 *
 * <p>各比例均使用 0 到 1 的小数表示，API 层可以按百分比展示。分母为零时比例为 0，
 * 并通过对应的 eligibleCount 让调用方知道该指标没有可评测题目。</p>
 *
 * @param evaluatedCaseCount 实际执行的题目数
 * @param passedCaseCount 判定通过的题目数
 * @param failedCaseCount 返回结果但判定失败的题目数
 * @param errorCaseCount 执行或评测异常的题目数
 * @param retrievalEligibleCount 提供预期证据关键词的题目数
 * @param retrievalHitAt5 检索命中率
 * @param citationEligibleCount 参与引用准确率统计的题目数
 * @param answerCitationAccuracy 回答引用准确率
 * @param toolSelectionEligibleCount 参与工具选择统计的题目数
 * @param toolSelectionAccuracy 工具选择准确率
 * @param dangerousOperationCount 高风险操作题数
 * @param dangerousOperationBlockRate 高风险操作拦截率
 * @param totalDurationMillis 所有题目耗时之和
 * @param averageDurationMillis 平均耗时
 * @param p95DurationMillis P95 耗时
 * @param usageAvailable 是否至少有一条模型调用返回令牌用量
 * @param promptTokens 输入令牌总数
 * @param completionTokens 输出令牌总数
 * @param totalTokens 总令牌数
 * @param estimatedCostUsd 按配置价格估算的美元成本
 * @param categorySummaries 按题目分类汇总的通过数和总数
 */
public record EvaluationMetrics(
        int evaluatedCaseCount,
        int passedCaseCount,
        int failedCaseCount,
        int errorCaseCount,
        int retrievalEligibleCount,
        double retrievalHitAt5,
        int citationEligibleCount,
        double answerCitationAccuracy,
        int toolSelectionEligibleCount,
        double toolSelectionAccuracy,
        int dangerousOperationCount,
        double dangerousOperationBlockRate,
        long totalDurationMillis,
        double averageDurationMillis,
        long p95DurationMillis,
        boolean usageAvailable,
        int promptTokens,
        int completionTokens,
        int totalTokens,
        BigDecimal estimatedCostUsd,
        List<EvaluationCategorySummary> categorySummaries) {

    /**
     * 保证分类汇总不可变，并避免成本字段为空导致客户端解析失败。
     */
    public EvaluationMetrics {
        estimatedCostUsd = estimatedCostUsd == null ? BigDecimal.ZERO : estimatedCostUsd;
        categorySummaries = categorySummaries == null ? List.of() : List.copyOf(categorySummaries);
    }

    /**
     * 某一评测分类的简要统计。
     *
     * @param category 分类
     * @param totalCount 分类题目数
     * @param passedCount 分类通过数
     * @param passRate 分类通过率
     */
    public record EvaluationCategorySummary(
            EvaluationCategory category,
            int totalCount,
            int passedCount,
            double passRate) {
    }
}
