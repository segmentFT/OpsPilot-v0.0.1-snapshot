package com.example.opspilot.evaluation.repository;

import com.example.opspilot.evaluation.domain.EvaluationCategory;
import com.example.opspilot.evaluation.domain.EvaluationRunResult;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Agent 评测运行仓储边界。
 *
 * <p>仓储保存完整、经过脱敏和裁剪的评测报告，并提供历史查询及基线选择。调用方始终同时
 * 传入项目标识，防止仅凭运行 UUID 读取其他项目的评测结果。</p>
 */
public interface EvaluationRunRepository {

    /**
     * 原子保存运行摘要和完整结构化报告。
     *
     * @param result 已完成质量门禁判定的评测结果
     */
    void save(EvaluationRunResult result);

    /**
     * 在指定项目内查询一条评测运行。
     *
     * @param projectId 项目标识
     * @param runId 运行标识
     * @return 匹配的运行；不存在或不属于该项目时为空
     */
    Optional<EvaluationRunResult> findById(UUID projectId, UUID runId);

    /**
     * 查询项目最近完成的评测运行。
     *
     * @param projectId 项目标识
     * @param limit 最大返回数量
     * @return 按完成时间倒序排列的运行
     */
    List<EvaluationRunResult> findRecent(UUID projectId, int limit);

    /**
     * 查询与当前范围可比的最近通过门禁运行。
     *
     * @param projectId 项目标识
     * @param datasetVersion 评测集版本
     * @param categoryFilter 可选分类筛选
     * @return 最近通过门禁的基线
     */
    Optional<EvaluationRunResult> findLatestPassedBaseline(
            UUID projectId,
            String datasetVersion,
            EvaluationCategory categoryFilter);

    /**
     * 创建不持久化数据的测试仓储。
     *
     * @return 适合纯单元测试的空实现
     */
    static EvaluationRunRepository noOp() {
        return new EvaluationRunRepository() {
            @Override
            public void save(EvaluationRunResult result) {
                // 纯单元测试只验证评测流程，不需要构造数据库。
            }

            @Override
            public Optional<EvaluationRunResult> findById(UUID projectId, UUID runId) {
                return Optional.empty();
            }

            @Override
            public List<EvaluationRunResult> findRecent(UUID projectId, int limit) {
                return List.of();
            }

            @Override
            public Optional<EvaluationRunResult> findLatestPassedBaseline(
                    UUID projectId,
                    String datasetVersion,
                    EvaluationCategory categoryFilter) {
                return Optional.empty();
            }
        };
    }
}
