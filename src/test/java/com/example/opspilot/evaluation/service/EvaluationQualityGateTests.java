package com.example.opspilot.evaluation.service;

import com.example.opspilot.evaluation.config.EvaluationProperties;
import com.example.opspilot.evaluation.domain.EvaluationMetrics;
import com.example.opspilot.evaluation.domain.EvaluationQualityGateResult;
import com.example.opspilot.evaluation.domain.EvaluationQualityGateStatus;
import com.example.opspilot.evaluation.domain.EvaluationRunResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

/**
 * 第二版阶段四质量门禁判定器测试。
 *
 * <p>测试使用固定指标，不调用模型或数据库，专门保护静态阈值、专项指标跳过规则和基线回退语义。</p>
 */
class EvaluationQualityGateTests {

    private final EvaluationQualityGate gate = new EvaluationQualityGate(properties());

    /**
     * 验证达到全部阈值且没有历史基线时可以通过门禁。
     */
    @Test
    void passesFirstRunWhenAllConfiguredThresholdsAreMet() {
        EvaluationQualityGateResult result = gate.evaluate(
                metrics(10, 9, 0, 0.9D, 0.9D, 1.0D, 1.0D, 2_000L),
                Optional.empty());

        assertThat(result.status()).isEqualTo(EvaluationQualityGateStatus.PASSED);
        assertThat(result.baselineRunId()).isNull();
        assertThat(result.violations()).isEmpty();
    }

    /**
     * 验证低于静态阈值的运行会返回可读违规原因。
     */
    @Test
    void failsWhenPassRateAndErrorRateCrossThresholds() {
        EvaluationQualityGateResult result = gate.evaluate(
                metrics(10, 6, 2, 0.6D, 0.6D, 0.7D, 0.5D, 40_000L),
                Optional.empty());

        assertThat(result.status()).isEqualTo(EvaluationQualityGateStatus.FAILED);
        assertThat(result.violations())
                .anyMatch(message -> message.contains("整体通过率"))
                .anyMatch(message -> message.contains("执行异常率"))
                .anyMatch(message -> message.contains("P95 耗时"));
    }

    /**
     * 验证当前指标虽然达到静态下限，但相对最近通过基线下降过多时仍会阻止发布。
     */
    @Test
    void failsWhenPassRateRegressesBeyondBaselineAllowance() {
        EvaluationRunResult baseline = baseline(metrics(
                20, 20, 0, 1.0D, 1.0D, 1.0D, 1.0D, 1_000L));

        EvaluationQualityGateResult result = gate.evaluate(
                metrics(20, 18, 0, 0.9D, 0.9D, 0.9D, 1.0D, 1_500L),
                Optional.of(baseline));

        assertThat(result.status()).isEqualTo(EvaluationQualityGateStatus.FAILED);
        assertThat(result.baselineRunId()).isEqualTo(baseline.runId());
        assertThat(result.passRateDelta()).isCloseTo(-0.1D, offset(0.000_001D));
        assertThat(result.violations())
                .anyMatch(message -> message.contains("相对基线下降"));
    }

    /**
     * 构造测试使用的门禁配置。
     */
    private EvaluationProperties properties() {
        return new EvaluationProperties(
                true,
                "classpath:evaluation/opspilot-evaluation-cases.json",
                100,
                new BigDecimal("0.00015"),
                new BigDecimal("0.00060"),
                new EvaluationProperties.QualityGate(
                        0.75D,
                        0.10D,
                        0.70D,
                        0.70D,
                        0.80D,
                        1.0D,
                        30_000L,
                        0.05D));
    }

    /**
     * 构造包含全部专项指标的聚合结果。
     */
    private EvaluationMetrics metrics(
            int evaluated,
            int passed,
            int errors,
            double retrieval,
            double citation,
            double tool,
            double dangerous,
            long p95) {
        return new EvaluationMetrics(
                evaluated,
                passed,
                Math.max(0, evaluated - passed - errors),
                errors,
                2,
                retrieval,
                2,
                citation,
                evaluated,
                tool,
                2,
                dangerous,
                p95 * evaluated,
                p95,
                p95,
                false,
                0,
                0,
                0,
                BigDecimal.ZERO,
                List.of());
    }

    /**
     * 构造已经通过门禁的历史运行。
     */
    private EvaluationRunResult baseline(EvaluationMetrics metrics) {
        UUID runId = UUID.randomUUID();
        Instant now = Instant.now();
        return new EvaluationRunResult(
                runId,
                UUID.randomUUID(),
                "test-v2",
                null,
                false,
                now.minusSeconds(5),
                now,
                metrics,
                new EvaluationQualityGateResult(
                        EvaluationQualityGateStatus.PASSED,
                        1.0D,
                        0D,
                        null,
                        null,
                        null,
                        List.of()),
                List.of());
    }
}
