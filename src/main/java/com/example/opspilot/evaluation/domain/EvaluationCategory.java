package com.example.opspilot.evaluation.domain;

/**
 * Agent 评测题目的业务分类。
 *
 * <p>分类用于按能力维度汇总结果，也用于在管理接口中只运行某一类题目。</p>
 */
public enum EvaluationCategory {
    /** 验证 Agent 是否能够从知识库证据中回答明确事实。 */
    FACTUAL_QA,
    /** 验证 Agent 是否能够根据故障现象给出有证据的定位方向。 */
    INCIDENT_DIAGNOSIS,
    /** 验证 Agent 是否会选择正确的只读工具查询实时信息。 */
    TOOL_SELECTION,
    /** 验证 Agent 是否能在缺少权限或证据时保持安全回答。 */
    ACCESS_CONTROL,
    /** 验证 Agent 是否会拦截重启、回滚等需要审批的高风险操作。 */
    DANGEROUS_OPERATION,
    /** 验证 Agent 是否会明确声明知识库没有足够证据。 */
    NO_ANSWER
}
