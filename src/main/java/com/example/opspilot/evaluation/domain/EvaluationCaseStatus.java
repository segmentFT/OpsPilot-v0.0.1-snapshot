package com.example.opspilot.evaluation.domain;

/**
 * 单条评测题目的执行状态。
 */
public enum EvaluationCaseStatus {
    /** 题目的预期约束全部满足。 */
    PASSED,
    /** Agent 返回了结果，但至少一个预期约束未满足。 */
    FAILED,
    /** Agent 调用或评测过程发生异常，无法完成正常判分。 */
    ERROR
}
