package com.example.opspilot.evaluation.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 一次完整 Agent 评测运行的结果。
 *
 * @param runId 评测运行唯一标识
 * @param projectId 被评测的项目唯一标识
 * @param datasetVersion 评测集版本
 * @param categoryFilter 本次运行使用的可选分类筛选；为空表示全部分类
 * @param failFast 是否在第一道执行异常后停止
 * @param startedAt 开始时间
 * @param finishedAt 结束时间
 * @param metrics 聚合指标
 * @param qualityGate 质量门禁判定结果
 * @param cases 每道题的详细判分结果
 */
public record EvaluationRunResult(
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
     * 创建结果时复制题目结果列表，确保报告生成后不会被修改。
     */
    public EvaluationRunResult {
        cases = cases == null ? List.of() : List.copyOf(cases);
    }
}
