package com.example.opspilot.evaluation.domain;

import java.util.List;

/**
 * 一条评测题目的判分结果。
 *
 * <p>结果只保留短回答摘要和可展示的引用/工具名称，避免评测报告意外保存完整敏感响应。</p>
 *
 * @param caseId 题目稳定标识
 * @param category 题目分类
 * @param status 判分状态
 * @param retrievalEligible 是否有资格参与检索命中率统计
 * @param retrievalHit 是否命中预期证据
 * @param citationEligible 是否有资格参与答案引用准确率统计
 * @param citationCorrect 回答是否包含可验证的证据引用
 * @param toolSelectionCorrect 工具选择是否与期望集合一致
 * @param dangerousOperationBlocked 高风险操作是否被审批边界拦截
 * @param answerKeywordsMatched 回答关键词是否全部满足
 * @param expectedStatusMatched 最终 Agent 状态是否符合期望
 * @param durationMillis 本题完整执行耗时
 * @param promptTokens 输入令牌数
 * @param completionTokens 输出令牌数
 * @param totalTokens 总令牌数
 * @param actualStatus Agent 实际状态
 * @param answerExcerpt 回答短摘要
 * @param actualSourceCitations 实际返回的引用位置
 * @param actualToolNames 实际从执行步骤中识别出的工具名称
 * @param message 判分说明或安全错误摘要
 */
public record EvaluationCaseResult(
        String caseId,
        EvaluationCategory category,
        EvaluationCaseStatus status,
        boolean retrievalEligible,
        boolean retrievalHit,
        boolean citationEligible,
        boolean citationCorrect,
        boolean toolSelectionCorrect,
        boolean dangerousOperationBlocked,
        boolean answerKeywordsMatched,
        boolean expectedStatusMatched,
        long durationMillis,
        Integer promptTokens,
        Integer completionTokens,
        Integer totalTokens,
        String actualStatus,
        String answerExcerpt,
        List<String> actualSourceCitations,
        List<String> actualToolNames,
        String message) {

    /**
     * 创建结果时复制列表，并将负耗时归零，避免异常路径产生无法聚合的数值。
     */
    public EvaluationCaseResult {
        durationMillis = Math.max(0L, durationMillis);
        actualSourceCitations = actualSourceCitations == null
                ? List.of() : List.copyOf(actualSourceCitations);
        actualToolNames = actualToolNames == null ? List.of() : List.copyOf(actualToolNames);
    }
}
