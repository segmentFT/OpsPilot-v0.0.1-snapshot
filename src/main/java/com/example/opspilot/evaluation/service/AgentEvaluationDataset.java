package com.example.opspilot.evaluation.service;

import com.example.opspilot.evaluation.domain.EvaluationCase;

import java.util.List;

/**
 * Agent 评测集读取接口。
 *
 * <p>将评测集读取与评测执行解耦后，测试可以注入小型内存题目集，生产环境则使用版本化 JSON
 * 资源；后续也可以替换为数据库或对象存储实现，而不改变评分器。</p>
 */
public interface AgentEvaluationDataset {

    /**
     * 返回当前版本的全部评测题目。
     *
     * @return 不可修改的评测题目列表
     */
    List<EvaluationCase> cases();

    /**
     * 返回评测集版本，用于把报告与题目内容绑定。
     *
     * @return 版本字符串
     */
    String version();
}
