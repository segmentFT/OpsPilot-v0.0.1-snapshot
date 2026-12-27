package com.example.opspilot.evaluation.domain;

/**
 * 一次评测运行的筛选选项。
 *
 * @param maxCases 本次最多运行的题目数
 * @param category 可选的题目分类；为空表示运行全部分类
 * @param failFast 是否在第一条 Agent 异常后停止后续题目
 */
public record EvaluationRunOptions(
        Integer maxCases,
        EvaluationCategory category,
        boolean failFast) {

    /**
     * 使用默认配置创建运行选项。
     *
     * @param defaultMaxCases 默认最多运行题目数
     * @return 已填充默认值的运行选项
     */
    public static EvaluationRunOptions defaults(int defaultMaxCases) {
        return new EvaluationRunOptions(defaultMaxCases, null, false);
    }

    /**
     * 校验并规范化运行选项。
     */
    public EvaluationRunOptions {
        if (maxCases == null) {
            maxCases = 100;
        }
        if (maxCases < 1 || maxCases > 1000) {
            throw new IllegalArgumentException("评测题目数量必须位于 1 到 1000 之间");
        }
    }
}
