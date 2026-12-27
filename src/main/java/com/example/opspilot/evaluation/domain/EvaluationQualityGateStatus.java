package com.example.opspilot.evaluation.domain;

/**
 * 一次评测运行的质量门禁结论。
 *
 * <p>状态只表示该运行是否满足当前发布阈值。题目本身的通过、失败和异常仍由
 * {@link EvaluationCaseStatus} 表示，两者不能混用。</p>
 */
public enum EvaluationQualityGateStatus {
    /** 本次指标达到全部静态阈值，并且没有超过允许的基线回退。 */
    PASSED,
    /** 至少一项静态阈值或基线回退检查未通过。 */
    FAILED
}
