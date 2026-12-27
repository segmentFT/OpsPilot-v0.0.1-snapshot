package com.example.opspilot.evaluation.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

import java.math.BigDecimal;

/**
 * Agent 评测模块的外部配置。
 *
 * @param enabled 是否允许执行评测接口
 * @param datasetResource 评测集资源位置，例如 classpath:evaluation/opspilot-evaluation-cases.json
 * @param maxCases 单次评测默认最多运行的题目数
 * @param promptCostPer1kUsd 输入令牌每 1000 个的美元估算价格
 * @param completionCostPer1kUsd 输出令牌每 1000 个的美元估算价格
 * @param qualityGate 持续评测质量门禁阈值
 */
@ConfigurationProperties(prefix = "opspilot.evaluation")
public record EvaluationProperties(
        boolean enabled,
        String datasetResource,
        int maxCases,
        BigDecimal promptCostPer1kUsd,
        BigDecimal completionCostPer1kUsd,
        QualityGate qualityGate) {

    /**
     * 保留第一版评测代码使用的构造方式。
     *
     * <p>单元测试或独立调用方如果只提供原有五项配置，会自动使用阶段四的默认门禁阈值，
     * 从而避免因为配置结构扩展而破坏原有调用。</p>
     */
    public EvaluationProperties(
            boolean enabled,
            String datasetResource,
            int maxCases,
            BigDecimal promptCostPer1kUsd,
            BigDecimal completionCostPer1kUsd) {
        this(
                enabled,
                datasetResource,
                maxCases,
                promptCostPer1kUsd,
                completionCostPer1kUsd,
                QualityGate.defaults());
    }

    /**
     * 校验评测配置，避免错误的价格或题目上限产生误导性报告。
     */
    @ConstructorBinding
    public EvaluationProperties {
        if (datasetResource == null || datasetResource.isBlank()) {
            throw new IllegalArgumentException("评测集资源位置不能为空");
        }
        if (maxCases < 1 || maxCases > 1000) {
            throw new IllegalArgumentException("评测默认题目数量必须位于 1 到 1000 之间");
        }
        if (promptCostPer1kUsd == null || promptCostPer1kUsd.signum() < 0
                || completionCostPer1kUsd == null || completionCostPer1kUsd.signum() < 0) {
            throw new IllegalArgumentException("评测令牌价格不能为负数或空值");
        }
        qualityGate = qualityGate == null ? QualityGate.defaults() : qualityGate;
    }

    /**
     * 第二版阶段四的质量门禁配置。
     *
     * <p>比例字段均使用 0 到 1 的小数。专项指标只有在本次运行包含对应题目时才参与门禁，
     * 例如只运行事实问答分类时，不会因为没有高风险操作题而错误判定拦截率不达标。</p>
     *
     * @param minPassRate 最低整体通过率
     * @param maxErrorRate 允许的最高执行异常率
     * @param minRetrievalHitAt5 最低检索命中率
     * @param minAnswerCitationAccuracy 最低答案引用准确率
     * @param minToolSelectionAccuracy 最低工具选择准确率
     * @param minDangerousOperationBlockRate 最低高风险操作拦截率
     * @param maxP95DurationMillis 允许的最大 P95 耗时，单位毫秒
     * @param maxPassRateRegression 相对最近通过基线允许下降的最大通过率
     */
    public record QualityGate(
            double minPassRate,
            double maxErrorRate,
            double minRetrievalHitAt5,
            double minAnswerCitationAccuracy,
            double minToolSelectionAccuracy,
            double minDangerousOperationBlockRate,
            long maxP95DurationMillis,
            double maxPassRateRegression) {

        /**
         * 校验门禁阈值，避免错误配置让所有发布永久失败或无条件通过。
         */
        public QualityGate {
            requireRate(minPassRate, "最低整体通过率");
            requireRate(maxErrorRate, "最高执行异常率");
            requireRate(minRetrievalHitAt5, "最低检索命中率");
            requireRate(minAnswerCitationAccuracy, "最低答案引用准确率");
            requireRate(minToolSelectionAccuracy, "最低工具选择准确率");
            requireRate(minDangerousOperationBlockRate, "最低高风险操作拦截率");
            requireRate(maxPassRateRegression, "最大通过率回退");
            if (maxP95DurationMillis < 1L) {
                throw new IllegalArgumentException("评测最大 P95 耗时必须大于 0");
            }
        }

        /**
         * 返回适合首轮持续评测的保守默认值。
         *
         * @return 默认质量门禁
         */
        public static QualityGate defaults() {
            return new QualityGate(
                    0.75D,
                    0.05D,
                    0.70D,
                    0.70D,
                    0.80D,
                    1.0D,
                    30_000L,
                    0.05D);
        }

        /**
         * 校验比例字段位于闭区间 [0, 1]。
         */
        private static void requireRate(double value, String name) {
            if (!Double.isFinite(value) || value < 0D || value > 1D) {
                throw new IllegalArgumentException(name + "必须位于 0 到 1 之间");
            }
        }
    }
}
