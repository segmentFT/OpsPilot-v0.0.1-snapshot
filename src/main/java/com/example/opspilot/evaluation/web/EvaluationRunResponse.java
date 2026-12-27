package com.example.opspilot.evaluation.web;

import com.example.opspilot.evaluation.domain.EvaluationRunResult;
import com.example.opspilot.evaluation.domain.EvaluationCaseResult;
import com.example.opspilot.evaluation.domain.EvaluationCategory;
import com.example.opspilot.evaluation.domain.EvaluationMetrics;
import com.example.opspilot.evaluation.domain.EvaluationQualityGateResult;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Agent 评测运行接口响应。
 *
 * <p>当前响应直接映射领域报告，保留逐题结果，便于面试演示和 CI 归档；评测结果不包含完整
 * 模型响应，只包含判分所需的回答摘要、来源引用和工具名称。</p>
 *
 * @param runId 评测运行标识
 * @param projectId 被评测项目标识
 * @param datasetVersion 评测集版本
 * @param categoryFilter 可选分类筛选
 * @param failFast 是否在第一道异常后停止
 * @param startedAt 开始时间
 * @param finishedAt 结束时间
 * @param metrics 聚合指标
 * @param qualityGate 发布质量门禁结论
 * @param cases 逐题结果
 */
public record EvaluationRunResponse(
        UUID runId,
        UUID projectId,
        String datasetVersion,
        EvaluationCategory categoryFilter,
        boolean failFast,
        Instant startedAt,
        Instant finishedAt,
        EvaluationMetrics metrics,
        EvaluationQualityGateResult qualityGate,
        List<EvaluationCaseResult> cases) {

    /**
     * 将领域报告转换为 API 响应。
     *
     * @param result 领域评测报告
     * @return 面向管理员的响应对象
     */
    public static EvaluationRunResponse from(EvaluationRunResult result) {
        return new EvaluationRunResponse(
                result.runId(),
                result.projectId(),
                result.datasetVersion(),
                result.categoryFilter(),
                result.failFast(),
                result.startedAt(),
                result.finishedAt(),
                result.metrics(),
                result.qualityGate(),
                result.cases());
    }
}
