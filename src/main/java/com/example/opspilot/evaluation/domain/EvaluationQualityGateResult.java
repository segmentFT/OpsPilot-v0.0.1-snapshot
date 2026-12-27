package com.example.opspilot.evaluation.domain;

import java.util.List;
import java.util.UUID;

/**
 * 质量门禁判定结果。
 *
 * <p>该对象同时保存当前运行的核心比率、可选基线和有限的中文违规说明，既供 API 展示，
 * 也会随完整评测报告持久化。违规说明只包含指标名称和数值，不包含模型回答或外部系统内容。</p>
 *
 * @param status 门禁最终状态
 * @param passRate 当前运行整体通过率
 * @param errorRate 当前运行执行异常率
 * @param baselineRunId 参与比较的最近通过基线运行标识；首次运行时为空
 * @param baselinePassRate 基线整体通过率；没有可比基线时为空
 * @param passRateDelta 当前通过率减去基线通过率；没有可比基线时为空
 * @param violations 未达到阈值的有限说明
 */
public record EvaluationQualityGateResult(
        EvaluationQualityGateStatus status,
        double passRate,
        double errorRate,
        UUID baselineRunId,
        Double baselinePassRate,
        Double passRateDelta,
        List<String> violations) {

    /**
     * 复制违规说明并校验必填状态，保证持久化报告不可变。
     */
    public EvaluationQualityGateResult {
        if (status == null) {
            throw new IllegalArgumentException("评测质量门禁状态不能为空");
        }
        violations = violations == null ? List.of() : List.copyOf(violations);
    }
}
