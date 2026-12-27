package com.example.opspilot.tool.repository;

import com.example.opspilot.tool.domain.ToolCallLog;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 基于 Spring JDBC 的工具调用日志仓储实现。
 */
@Repository
public class JdbcToolCallLogRepository implements ToolCallLogRepository {

    private static final String COLUMNS = """
            id, conversation_id, tool_name, request_summary, status,
            latency_ms, error_message, trace_id, span_id, created_at
            """;

    private final JdbcTemplate jdbcTemplate;
    private final RowMapper<ToolCallLog> rowMapper = this::mapRow;

    /**
     * 创建工具调用日志仓储。
     *
     * @param jdbcTemplate Spring JDBC 操作入口
     */
    public JdbcToolCallLogRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 插入调用开始日志。
     *
     * @param log 待保存日志
     */
    @Override
    public void create(ToolCallLog log) {
        jdbcTemplate.update("""
                        INSERT INTO tool_call_log (
                            id, conversation_id, tool_name, request_summary,
                            status, latency_ms, error_message, trace_id, span_id, created_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                log.id(), log.conversationId(), log.toolName(), log.requestSummary(),
                log.status(), log.latencyMillis(), log.errorMessage(),
                log.traceId(), log.spanId(),
                Timestamp.from(log.createdAt()));
    }

    /**
     * 收敛工具调用完成状态。
     *
     * @param id 日志标识
     * @param status 新状态
     * @param latencyMillis 调用耗时
     * @param errorMessage 安全错误摘要
     */
    @Override
    public void finish(UUID id, String status, long latencyMillis, String errorMessage) {
        jdbcTemplate.update("""
                        UPDATE tool_call_log
                        SET status = ?, latency_ms = ?, error_message = ?
                        WHERE id = ?
                        """,
                status, latencyMillis, errorMessage, id);
    }

    /**
     * 按可选条件查询最近工具调用日志。
     *
     * @param toolName 可选工具名称
     * @param status 可选调用状态
     * @param limit 最大返回数量
     * @return 日志列表
     */
    @Override
    public List<ToolCallLog> findRecent(String toolName, String status, int limit) {
        return findRecent(toolName, status, null, limit);
    }

    /**
     * 按可选工具名称、状态和 traceId 查询最近工具调用日志。
     *
     * @param toolName 可选工具名称
     * @param status 可选状态
     * @param traceId 可选链路标识
     * @param limit 最大返回数量
     * @return 日志列表
     */
    @Override
    public List<ToolCallLog> findRecent(
            String toolName,
            String status,
            String traceId,
            int limit) {
        StringBuilder sql = new StringBuilder("SELECT ").append(COLUMNS)
                .append(" FROM tool_call_log WHERE 1 = 1");
        List<Object> arguments = new ArrayList<>();
        if (toolName != null && !toolName.isBlank()) {
            sql.append(" AND tool_name = ?");
            arguments.add(toolName);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND status = ?");
            arguments.add(status);
        }
        if (traceId != null && !traceId.isBlank()) {
            sql.append(" AND trace_id = ?");
            arguments.add(traceId);
        }
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT ?");
        arguments.add(limit);
        return jdbcTemplate.query(sql.toString(), rowMapper, arguments.toArray());
    }

    /**
     * 将数据库行转换为工具调用日志。
     *
     * @param resultSet JDBC 结果集
     * @param rowNumber 当前行号
     * @return 工具调用日志
     * @throws SQLException 字段读取失败时抛出
     */
    private ToolCallLog mapRow(ResultSet resultSet, int rowNumber) throws SQLException {
        Timestamp createdAt = resultSet.getTimestamp("created_at");
        return new ToolCallLog(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("conversation_id", UUID.class),
                resultSet.getString("tool_name"),
                resultSet.getString("request_summary"),
                resultSet.getString("status"),
                resultSet.getObject("latency_ms", Long.class),
                resultSet.getString("error_message"),
                resultSet.getString("trace_id"),
                resultSet.getString("span_id"),
                createdAt == null ? null : createdAt.toInstant());
    }
}
