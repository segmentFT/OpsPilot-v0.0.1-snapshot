package com.example.opspilot.agent.domain;

/**
 * Agent 一次编排请求的最终状态。
 */
public enum AgentExecutionStatus {
    /** 已完成知识检索和模型回答，且至少存在一条知识库证据。 */
    COMPLETED,
    /** 已生成回答，但知识库没有返回足够证据，回答必须谨慎解释。 */
    COMPLETED_WITHOUT_EVIDENCE,
    /** 外部模型不可用，使用本地规则根据检索结果生成了降级回答。 */
    COMPLETED_WITH_FALLBACK
}
