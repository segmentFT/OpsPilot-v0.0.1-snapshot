package com.example.opspilot.evaluation.repository;

import com.example.opspilot.evaluation.domain.EvaluationCategory;
import com.example.opspilot.evaluation.domain.EvaluationRunResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 使用 PostgreSQL JSONB 保存 Agent 评测报告的 JDBC 仓储。
 *
 * <p>常用筛选字段和门禁状态单独建列，便于按项目、版本和范围快速选择基线；逐题结果和
 * 分类指标保留在结构化 JSONB 报告中，避免数据库表随着评测指标扩展频繁增加几十个字段。</p>
 */
@Repository
public class JdbcEvaluationRunRepository implements EvaluationRunRepository {

    private static final String SELECT_REPORT = "SELECT report_json FROM agent_evaluation_run ";

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    /**
     * 创建评测运行 JDBC 仓储。
     *
     * @param jdbcTemplate Spring JDBC 操作入口
     * @param objectMapper 应用统一 JSON 映射器
     */
    public JdbcEvaluationRunRepository(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 保存一条完整评测运行。
     *
     * <p>报告由应用内可信领域对象序列化，不拼接到 SQL 文本中。JSON 字符串通过参数绑定后
     * 显式转换为 JSONB，避免题目内容或回答摘要影响 SQL 结构。</p>
     */
    @Override
    public void save(EvaluationRunResult result) {
        String reportJson = writeReport(result);
        jdbcTemplate.update("""
                        INSERT INTO agent_evaluation_run (
                            id, project_id, dataset_version, category_filter, fail_fast,
                            gate_status, baseline_run_id, evaluated_case_count, passed_case_count,
                            error_case_count, pass_rate, started_at, finished_at, report_json
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS JSONB))
                        """,
                result.runId(),
                result.projectId(),
                result.datasetVersion(),
                result.categoryFilter() == null ? null : result.categoryFilter().name(),
                result.failFast(),
                result.qualityGate().status().name(),
                result.qualityGate().baselineRunId(),
                result.metrics().evaluatedCaseCount(),
                result.metrics().passedCaseCount(),
                result.metrics().errorCaseCount(),
                result.qualityGate().passRate(),
                Timestamp.from(result.startedAt()),
                Timestamp.from(result.finishedAt()),
                reportJson);
    }

    /**
     * 按项目和运行标识读取报告，项目条件同时承担租户隔离作用。
     */
    @Override
    public Optional<EvaluationRunResult> findById(UUID projectId, UUID runId) {
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    SELECT_REPORT + "WHERE project_id = ? AND id = ?",
                    this::mapReport,
                    projectId,
                    runId));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    /**
     * 查询项目最近完成的有限数量报告。
     */
    @Override
    public List<EvaluationRunResult> findRecent(UUID projectId, int limit) {
        return jdbcTemplate.query(
                SELECT_REPORT + "WHERE project_id = ? ORDER BY finished_at DESC, id DESC LIMIT ?",
                this::mapReport,
                projectId,
                limit);
    }

    /**
     * 选择相同题目集版本和分类范围下最近一次通过门禁的运行作为基线。
     */
    @Override
    public Optional<EvaluationRunResult> findLatestPassedBaseline(
            UUID projectId,
            String datasetVersion,
            EvaluationCategory categoryFilter) {
        String category = categoryFilter == null ? null : categoryFilter.name();
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(
                    SELECT_REPORT + """
                            WHERE project_id = ?
                              AND dataset_version = ?
                              AND gate_status = 'PASSED'
                              AND (category_filter = ? OR (category_filter IS NULL AND ? IS NULL))
                            ORDER BY finished_at DESC, id DESC
                            LIMIT 1
                            """,
                    this::mapReport,
                    projectId,
                    datasetVersion,
                    category,
                    category));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    /**
     * 把数据库 JSONB 文本还原为不可变领域报告。
     */
    private EvaluationRunResult mapReport(ResultSet resultSet, int rowNumber) throws SQLException {
        String reportJson = resultSet.getString("report_json");
        try {
            return objectMapper.readValue(reportJson, EvaluationRunResult.class);
        } catch (JsonProcessingException exception) {
            throw new SQLException("数据库中的 Agent 评测报告无法解析", exception);
        }
    }

    /**
     * 将领域报告转换为 JSON；序列化失败表示应用契约损坏，应阻止写入不完整历史。
     */
    private String writeReport(EvaluationRunResult result) {
        try {
            return objectMapper.writeValueAsString(result);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Agent 评测报告序列化失败", exception);
        }
    }
}
