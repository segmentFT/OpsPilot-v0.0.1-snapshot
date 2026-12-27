package com.example.opspilot.audit.repository;

import com.example.opspilot.audit.domain.AuditEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

/**
 * 基于 Spring JDBC 的审计事件仓储实现。
 *
 * <p>写入采用单条 INSERT，事件的唯一标识由应用生成，便于在服务日志和数据库记录之间关联。</p>
 */
@Repository
public class JdbcAuditRepository implements AuditRepository {

    private static final String COLUMNS = """
            id, actor_id, project_id, action, resource_type, resource_id, detail_summary,
            trace_id, span_id, created_at
            """;

    private final JdbcTemplate jdbcTemplate;
    private final RowMapper<AuditEvent> rowMapper = this::mapRow;

    /**
     * 创建 JDBC 审计仓储。
     *
     * @param jdbcTemplate Spring JDBC 操作入口
     */
    public JdbcAuditRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 追加一条审计事件。
     *
     * @param event 审计事件
     */
    @Override
    public void append(AuditEvent event) {
        jdbcTemplate.update("""
                        INSERT INTO audit_event (
                            id, actor_id, project_id, action, resource_type, resource_id, detail_summary,
                            trace_id, span_id, created_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                event.id(),
                event.actorId(),
                event.projectId(),
                event.action(),
                event.resourceType(),
                event.resourceId(),
                event.detailSummary(),
                event.traceId(),
                event.spanId(),
                Timestamp.from(event.createdAt()));
    }

    /**
     * 查询最新审计事件。
     *
     * @param limit 最大返回数量
     * @return 审计事件列表
     */
    @Override
    public List<AuditEvent> findRecent(int limit) {
        return findRecent(null, null, null, limit);
    }

    /**
     * 按可选条件查询最近审计事件。
     *
     * @param projectId 可选项目标识
     * @param actorId 可选操作者标识
     * @param resourceType 可选资源类型
     * @param limit 最大返回数量
     * @return 匹配的审计事件
     */
    @Override
    public List<AuditEvent> findRecent(
            UUID projectId,
            UUID actorId,
            String resourceType,
            String traceId,
            int limit) {
        StringBuilder sql = new StringBuilder("SELECT ").append(COLUMNS)
                .append(" FROM audit_event WHERE 1 = 1");
        java.util.List<Object> arguments = new java.util.ArrayList<>();
        if (projectId != null) {
            sql.append(" AND project_id = ?");
            arguments.add(projectId);
        }
        if (actorId != null) {
            sql.append(" AND actor_id = ?");
            arguments.add(actorId);
        }
        if (resourceType != null && !resourceType.isBlank()) {
            sql.append(" AND resource_type = ?");
            arguments.add(resourceType);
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
     * 将数据库结果行转换为审计事件领域对象。
     *
     * @param resultSet JDBC 结果集
     * @param rowNumber 当前行号
     * @return 审计事件
     * @throws SQLException 字段读取失败时抛出
     */
    private AuditEvent mapRow(ResultSet resultSet, int rowNumber) throws SQLException {
        Timestamp createdAt = resultSet.getTimestamp("created_at");
        return new AuditEvent(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("actor_id", UUID.class),
                resultSet.getObject("project_id", UUID.class),
                resultSet.getString("action"),
                resultSet.getString("resource_type"),
                resultSet.getString("resource_id"),
                resultSet.getString("detail_summary"),
                resultSet.getString("trace_id"),
                resultSet.getString("span_id"),
                createdAt == null ? null : createdAt.toInstant());
    }
}
