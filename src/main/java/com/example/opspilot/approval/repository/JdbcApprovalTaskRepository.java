package com.example.opspilot.approval.repository;

import com.example.opspilot.approval.domain.ApprovalStatus;
import com.example.opspilot.approval.domain.ApprovalTask;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 基于 Spring JDBC 的审批任务仓储实现。
 *
 * <p>工具参数和执行结果使用 PostgreSQL JSONB 保存。所有状态变更 SQL 都带有期望状态条件，
 * 用数据库更新行数表达并发竞争结果，避免先查后改造成的审批覆盖或重复执行。</p>
 */
@Repository
public class JdbcApprovalTaskRepository implements ApprovalTaskRepository {

    private static final String COLUMNS = """
            id, project_id, requester_id, tool_definition_id, tool_name, request_summary,
            request_arguments, request_hash, tool_contract_hash, idempotency_key, status,
            expires_at, decision_by, decision_reason, decision_at, execution_lease_until,
            execution_attempts, execution_result, execution_failure, executed_at, created_at, updated_at
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final RowMapper<ApprovalTask> rowMapper = this::mapRow;

    /**
     * 创建审批任务 JDBC 仓储。
     *
     * @param jdbcTemplate Spring JDBC 操作入口
     * @param objectMapper JSON 参数和结果映射器
     */
    public JdbcApprovalTaskRepository(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 插入一个等待决策的审批任务。
     *
     * @param task 待保存任务
     */
    @Override
    public void insert(ApprovalTask task) {
        jdbcTemplate.update("""
                        INSERT INTO approval_task (
                            id, project_id, requester_id, tool_definition_id, tool_name,
                            request_summary, request_arguments, request_hash, tool_contract_hash,
                            idempotency_key, status, expires_at, execution_attempts,
                            created_at, updated_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                task.id(),
                task.projectId(),
                task.requesterId(),
                task.toolDefinitionId(),
                task.toolName(),
                task.requestSummary(),
                writeJson(task.requestArguments()),
                task.requestHash(),
                task.toolContractHash(),
                task.idempotencyKey(),
                task.status().name(),
                timestamp(task.expiresAt()),
                task.executionAttempts(),
                timestamp(task.createdAt()),
                timestamp(task.updatedAt()));
    }

    /**
     * 按唯一标识查询审批任务。
     *
     * @param id 审批任务唯一标识
     * @return 任务存在时返回领域快照
     */
    @Override
    public Optional<ApprovalTask> findById(UUID id) {
        return jdbcTemplate.query(
                        "SELECT " + COLUMNS + " FROM approval_task WHERE id = ? AND status <> 'NOT_USED'",
                        rowMapper,
                        id)
                .stream()
                .findFirst();
    }

    /**
     * 在申请人、项目和工具范围内按幂等键查询已有任务。
     *
     * @param projectId 项目标识
     * @param requesterId 申请人标识
     * @param toolName 工具稳定名称
     * @param idempotencyKey 调用方幂等键
     * @return 已存在的任务
     */
    @Override
    public Optional<ApprovalTask> findByIdempotencyKey(
            UUID projectId,
            UUID requesterId,
            String toolName,
            String idempotencyKey) {
        return jdbcTemplate.query("""
                        SELECT %s FROM approval_task
                        WHERE project_id = ? AND requester_id = ? AND tool_name = ?
                          AND idempotency_key = ? AND status <> 'NOT_USED'
                        """.formatted(COLUMNS),
                        rowMapper,
                        projectId,
                        requesterId,
                        toolName,
                        idempotencyKey)
                .stream()
                .findFirst();
    }

    /**
     * 查询当前申请人可以在 Agent 中使用的已批准写工具任务。
     *
     * <p>查询在数据库层同时执行项目、申请人和状态过滤。这样 Agent 不需要加载其他用户的
     * 审批记录，也不会因为应用层遗漏过滤条件而暴露高风险操作授权。</p>
     *
     * @param projectId 项目标识
     * @param requesterId Agent 当前用户标识
     * @param now 当前时间
     * @return 可见审批任务，按创建时间倒序排列
     */
    @Override
    public List<ApprovalTask> findAgentVisibleByProjectAndRequester(
            UUID projectId,
            UUID requesterId,
            Instant now) {
        return jdbcTemplate.query("""
                        SELECT %s FROM approval_task
                        WHERE project_id = ? AND requester_id = ?
                          AND status IN ('APPROVED', 'EXECUTION_FAILED', 'EXECUTED')
                          AND (status = 'EXECUTED' OR expires_at > ?)
                        ORDER BY created_at DESC
                        """.formatted(COLUMNS),
                rowMapper,
                projectId,
                requesterId,
                timestamp(now));
    }

    /**
     * 按审批参数指纹精确查找 Agent 可以执行或幂等重放的任务。
     *
     * @param projectId 项目标识
     * @param requesterId Agent 当前用户标识
     * @param toolName 工具稳定名称
     * @param requestHash 工具名称和参数指纹
     * @param now 当前时间
     * @return 匹配到的最新任务
     */
    @Override
    public Optional<ApprovalTask> findAgentExecutable(
            UUID projectId,
            UUID requesterId,
            String toolName,
            String requestHash,
            Instant now) {
        return jdbcTemplate.query("""
                        SELECT %s FROM approval_task
                        WHERE project_id = ? AND requester_id = ? AND tool_name = ?
                          AND request_hash = ?
                          AND status IN ('APPROVED', 'EXECUTION_FAILED', 'EXECUTED')
                          AND (status = 'EXECUTED' OR expires_at > ?)
                        ORDER BY created_at DESC
                        LIMIT 1
                        """.formatted(COLUMNS),
                rowMapper,
                projectId,
                requesterId,
                toolName,
                requestHash,
                timestamp(now))
                .stream()
                .findFirst();
    }

    /**
     * 查询项目最近的审批任务。
     *
     * @param projectId 项目标识
     * @param limit 最大返回数量
     * @return 按创建时间倒序排列的任务列表
     */
    @Override
    public List<ApprovalTask> findRecentByProject(UUID projectId, int limit) {
        return jdbcTemplate.query("""
                        SELECT %s FROM approval_task
                        WHERE project_id = ? AND status <> 'NOT_USED'
                        ORDER BY created_at DESC
                        LIMIT ?
                        """.formatted(COLUMNS),
                rowMapper,
                projectId,
                limit);
    }

    /**
     * 将超过有效期且尚未成功执行的任务标记为已过期。
     *
     * @param id 审批任务标识
     * @param now 当前时间
     * @return 实际更新行数
     */
    @Override
    public int markExpired(UUID id, Instant now) {
        return jdbcTemplate.update("""
                        UPDATE approval_task
                        SET status = 'EXPIRED', execution_lease_until = NULL, updated_at = ?
                        WHERE id = ?
                          AND expires_at <= ?
                          AND (
                              status IN ('PENDING', 'APPROVED', 'EXECUTION_FAILED')
                              OR (status = 'EXECUTING' AND execution_lease_until <= ?)
                          )
                        """,
                timestamp(now),
                id,
                timestamp(now),
                timestamp(now));
    }

    /**
     * 原子完成等待任务的批准或拒绝。
     *
     * @param id 审批任务标识
     * @param status 目标状态
     * @param decisionBy 决策人标识
     * @param reason 决策理由
     * @param now 决策时间
     * @return 实际更新行数
     */
    @Override
    public int decide(UUID id, ApprovalStatus status, UUID decisionBy, String reason, Instant now) {
        if (status != ApprovalStatus.APPROVED && status != ApprovalStatus.REJECTED) {
            throw new IllegalArgumentException("审批决定状态只能是 APPROVED 或 REJECTED");
        }
        return jdbcTemplate.update("""
                        UPDATE approval_task
                        SET status = ?, decision_by = ?, decision_reason = ?, decision_at = ?,
                            updated_at = ?
                        WHERE id = ? AND status = 'PENDING' AND expires_at > ?
                        """,
                status.name(),
                decisionBy,
                reason,
                timestamp(now),
                timestamp(now),
                id,
                timestamp(now));
    }

    /**
     * 原子领取可执行任务并写入租约。
     *
     * @param id 审批任务标识
     * @param now 当前时间
     * @param leaseUntil 租约截止时间
     * @return 实际更新行数
     */
    @Override
    public int claimExecution(UUID id, Instant now, Instant leaseUntil) {
        return jdbcTemplate.update("""
                        UPDATE approval_task
                        SET status = 'EXECUTING', execution_lease_until = ?,
                            execution_attempts = execution_attempts + 1,
                            execution_failure = NULL, updated_at = ?
                        WHERE id = ? AND expires_at > ?
                          AND (
                              status IN ('APPROVED', 'EXECUTION_FAILED')
                              OR (status = 'EXECUTING' AND execution_lease_until <= ?)
                          )
                        """,
                timestamp(leaseUntil),
                timestamp(now),
                id,
                timestamp(now),
                timestamp(now));
    }

    /**
     * 保存工具成功结果并结束执行租约。
     *
     * @param id 审批任务标识
     * @param result 工具执行结果
     * @param now 完成时间
     * @return 实际更新行数
     */
    @Override
    public int markExecuted(UUID id, JsonNode result, Instant now) {
        return jdbcTemplate.update("""
                        UPDATE approval_task
                        SET status = 'EXECUTED', execution_result = ?::jsonb,
                            execution_lease_until = NULL, executed_at = ?, updated_at = ?
                        WHERE id = ? AND status = 'EXECUTING'
                        """,
                writeJson(result),
                timestamp(now),
                timestamp(now),
                id);
    }

    /**
     * 保存安全失败摘要，并把任务转为可重试状态。
     *
     * @param id 审批任务标识
     * @param failure 安全失败摘要
     * @param now 失败时间
     * @return 实际更新行数
     */
    @Override
    public int markExecutionFailed(UUID id, String failure, Instant now) {
        return jdbcTemplate.update("""
                        UPDATE approval_task
                        SET status = 'EXECUTION_FAILED', execution_failure = ?,
                            execution_lease_until = NULL, updated_at = ?
                        WHERE id = ? AND status = 'EXECUTING'
                        """,
                failure,
                timestamp(now),
                id);
    }

    /**
     * 将 JDBC 结果行映射为审批任务领域对象。
     *
     * @param resultSet JDBC 结果集
     * @param rowNumber 当前结果行号
     * @return 审批任务快照
     * @throws SQLException 数据库字段读取失败时抛出
     */
    private ApprovalTask mapRow(ResultSet resultSet, int rowNumber) throws SQLException {
        return new ApprovalTask(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("project_id", UUID.class),
                resultSet.getObject("requester_id", UUID.class),
                resultSet.getObject("tool_definition_id", UUID.class),
                resultSet.getString("tool_name"),
                resultSet.getString("request_summary"),
                readJson(resultSet.getString("request_arguments")),
                resultSet.getString("request_hash"),
                resultSet.getString("tool_contract_hash"),
                resultSet.getString("idempotency_key"),
                ApprovalStatus.valueOf(resultSet.getString("status")),
                instant(resultSet.getTimestamp("expires_at")),
                resultSet.getObject("decision_by", UUID.class),
                resultSet.getString("decision_reason"),
                instant(resultSet.getTimestamp("decision_at")),
                instant(resultSet.getTimestamp("execution_lease_until")),
                resultSet.getInt("execution_attempts"),
                readJson(resultSet.getString("execution_result")),
                resultSet.getString("execution_failure"),
                instant(resultSet.getTimestamp("executed_at")),
                instant(resultSet.getTimestamp("created_at")),
                instant(resultSet.getTimestamp("updated_at")));
    }

    /**
     * 将 JSON 节点序列化为 PostgreSQL JSONB 可接受的文本。
     *
     * @param value JSON 节点
     * @return JSON 文本；空节点返回 {@code null}
     * @throws IllegalStateException 序列化失败时抛出
     */
    private String writeJson(JsonNode value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("审批 JSON 数据序列化失败", exception);
        }
    }

    /**
     * 将数据库 JSONB 文本解析为 JSON 节点。
     *
     * @param value JSON 文本
     * @return JSON 节点；数据库值为空时返回 {@code null}
     * @throws SQLException JSON 内容损坏时抛出
     */
    private JsonNode readJson(String value) throws SQLException {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.readTree(value);
        } catch (JsonProcessingException exception) {
            throw new SQLException("审批 JSON 数据无法解析", exception);
        }
    }

    /**
     * 将时间点转换为 JDBC 时间戳。
     *
     * @param value 时间点
     * @return JDBC 时间戳；时间为空时返回 {@code null}
     */
    private Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    /**
     * 将 JDBC 时间戳转换为时间点。
     *
     * @param value JDBC 时间戳
     * @return 时间点；数据库值为空时返回 {@code null}
     */
    private Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
