package com.example.opspilot.evaluation.web;

import com.example.opspilot.evaluation.domain.EvaluationCategory;
import com.example.opspilot.evaluation.domain.EvaluationRunOptions;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Agent 评测运行接口请求。
 *
 * @param maxCases 本次最多运行的题目数；为空时使用服务端默认值
 * @param category 可选分类；为空时运行全部分类
 * @param failFast 是否在第一道异常题目后停止
 */
public record EvaluationRunRequest(
        @Min(value = 1, message = "评测题目数必须大于 0")
        @Max(value = 1000, message = "评测题目数不能超过 1000")
        Integer maxCases,
        EvaluationCategory category,
        Boolean failFast) {

    /**
     * 将 Web 请求转换为不依赖控制器的应用层选项。
     *
     * @param defaultMaxCases 服务端默认题目数
     * @return 评测运行选项
     */
    public EvaluationRunOptions toOptions(int defaultMaxCases) {
        return new EvaluationRunOptions(
                maxCases == null ? defaultMaxCases : maxCases,
                category,
                Boolean.TRUE.equals(failFast));
    }
}
