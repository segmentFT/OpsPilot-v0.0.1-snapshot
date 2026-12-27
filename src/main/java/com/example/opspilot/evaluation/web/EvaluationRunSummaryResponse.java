package com.example.opspilot.evaluation.web;

import com.example.opspilot.evaluation.domain.EvaluationCategory;
import com.example.opspilot.evaluation.domain.EvaluationMetrics;
import com.example.opspilot.evaluation.domain.EvaluationQualityGateResult;
import com.example.opspilot.evaluation.domain.EvaluationRunResult;

import java.time.Instant;
import java.util.UUID;

/**
 * 评测历史列表使用的运行摘要。
 *
 * <p>列表保留运行范围、聚合指标和门禁结论，但不重复返回每道题的回答摘要和引用，避免一次
 * 查询几十条历史时产生过大的响应。管理员需要逐题信息时可以继续调用单次详情接口。</p>
 *
 * @param runId 评测运行标识
 * @param projectId 项目标识
 * @param datasetVersion 题目集版本
 * @param categoryFilter 可选分类筛选
 * @param failFast 是否在第一道异常后停止
 * @param startedAt 开始时间
 * @param finishedAt 完成时间
 * @param metrics 聚合指标
 * @param qualityGate 质量门禁结论
 */
public record EvaluationRunSummaryResponse(
        UUID runId,
        UUID projectId,
        String datasetVersion,
        EvaluationCategory categoryFilter,
        boolean failFast,
        Instant startedAt,
        Instant finishedAt,
        EvaluationMetrics metrics,
        EvaluationQualityGateResult qualityGate) {

    /**
     * 从完整领域报告提取历史列表需要的有限字段。
     *
     * @param result 完整评测报告
     * @return 不包含逐题结果的运行摘要
     */
    public static EvaluationRunSummaryResponse from(EvaluationRunResult result) {
        return new EvaluationRunSummaryResponse(
                result.runId(),
                result.projectId(),
                result.datasetVersion(),
                result.categoryFilter(),
                result.failFast(),
                result.startedAt(),
                result.finishedAt(),
                result.metrics(),
                result.qualityGate());
    }
}
