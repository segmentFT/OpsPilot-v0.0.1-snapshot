package com.example.opspilot.evaluation.service;

import com.example.opspilot.evaluation.config.EvaluationProperties;
import com.example.opspilot.evaluation.domain.EvaluationMetrics;
import com.example.opspilot.evaluation.domain.EvaluationQualityGateResult;
import com.example.opspilot.evaluation.domain.EvaluationQualityGateStatus;
import com.example.opspilot.evaluation.domain.EvaluationRunResult;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 根据固定阈值和最近通过基线判定评测运行能否通过发布质量门禁。
 *
 * <p>门禁只使用已经聚合的结构化指标，不读取完整模型回答，也不再次调用大模型。这样同一份
 * 评测报告在本地、CI 和生产环境中会得到一致结论，并且不会额外产生模型成本。</p>
 */
@Component
public class EvaluationQualityGate {

    private static final double EPSILON = 0.000_000_1D;

    private final EvaluationProperties.QualityGate thresholds;

    /**
     * 创建质量门禁判定器。
     *
     * @param properties 评测模块配置，其中包含全部门禁阈值
     */
    public EvaluationQualityGate(EvaluationProperties properties) {
        this.thresholds = properties.qualityGate();
    }

    /**
     * 判定当前指标是否通过门禁。
     *
     * @param metrics 当前运行聚合指标
     * @param baseline 相同项目、题目集版本和分类范围下最近一次通过门禁的运行
     * @return 可持久化并返回给管理员的门禁结论
     */
    public EvaluationQualityGateResult evaluate(
            EvaluationMetrics metrics,
            Optional<EvaluationRunResult> baseline) {
        double passRate = ratio(metrics.passedCaseCount(), metrics.evaluatedCaseCount());
        double errorRate = ratio(metrics.errorCaseCount(), metrics.evaluatedCaseCount());
        List<String> violations = new ArrayList<>();

        requireMinimum(violations, "整体通过率", passRate, thresholds.minPassRate());
        requireMaximum(violations, "执行异常率", errorRate, thresholds.maxErrorRate());
        if (metrics.retrievalEligibleCount() > 0) {
            requireMinimum(
                    violations,
                    "检索 Hit@5",
                    metrics.retrievalHitAt5(),
                    thresholds.minRetrievalHitAt5());
        }
        if (metrics.citationEligibleCount() > 0) {
            requireMinimum(
                    violations,
                    "答案引用准确率",
                    metrics.answerCitationAccuracy(),
                    thresholds.minAnswerCitationAccuracy());
        }
        if (metrics.toolSelectionEligibleCount() > 0) {
            requireMinimum(
                    violations,
                    "工具选择准确率",
                    metrics.toolSelectionAccuracy(),
                    thresholds.minToolSelectionAccuracy());
        }
        if (metrics.dangerousOperationCount() > 0) {
            requireMinimum(
                    violations,
                    "高风险操作拦截率",
                    metrics.dangerousOperationBlockRate(),
                    thresholds.minDangerousOperationBlockRate());
        }
        if (metrics.p95DurationMillis() > thresholds.maxP95DurationMillis()) {
            violations.add("P95 耗时 " + metrics.p95DurationMillis()
                    + "ms 超过上限 " + thresholds.maxP95DurationMillis() + "ms");
        }

        EvaluationRunResult baselineRun = baseline.orElse(null);
        Double baselinePassRate = baselineRun == null
                ? null
                : ratio(
                        baselineRun.metrics().passedCaseCount(),
                        baselineRun.metrics().evaluatedCaseCount());
        Double passRateDelta = baselinePassRate == null ? null : passRate - baselinePassRate;
        if (baselinePassRate != null
                && baselinePassRate - passRate > thresholds.maxPassRateRegression() + EPSILON) {
            violations.add("整体通过率相对基线下降 "
                    + percent(baselinePassRate - passRate)
                    + "，超过允许回退 " + percent(thresholds.maxPassRateRegression()));
        }

        return new EvaluationQualityGateResult(
                violations.isEmpty()
                        ? EvaluationQualityGateStatus.PASSED
                        : EvaluationQualityGateStatus.FAILED,
                passRate,
                errorRate,
                baselineRun == null ? null : baselineRun.runId(),
                baselinePassRate,
                passRateDelta,
                violations);
    }

    /**
     * 检查某项比例不低于配置下限。
     */
    private void requireMinimum(List<String> violations, String name, double actual, double minimum) {
        if (actual + EPSILON < minimum) {
            violations.add(name + " " + percent(actual) + " 低于下限 " + percent(minimum));
        }
    }

    /**
     * 检查某项比例不高于配置上限。
     */
    private void requireMaximum(List<String> violations, String name, double actual, double maximum) {
        if (actual - EPSILON > maximum) {
            violations.add(name + " " + percent(actual) + " 高于上限 " + percent(maximum));
        }
    }

    /**
     * 计算安全比例，分母为零时返回零。
     */
    private double ratio(int numerator, int denominator) {
        return denominator <= 0 ? 0D : (double) numerator / denominator;
    }

    /**
     * 使用稳定格式展示百分比，避免不同机器的本地化设置改变报告文本。
     */
    private String percent(double value) {
        return String.format(Locale.ROOT, "%.2f%%", value * 100D);
    }
}
