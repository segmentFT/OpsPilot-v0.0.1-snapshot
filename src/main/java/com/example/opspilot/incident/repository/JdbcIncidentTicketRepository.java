package com.example.opspilot.incident.repository;

import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.incident.domain.IncidentDeliveryStatus;
import com.example.opspilot.incident.domain.IncidentTicket;
import com.example.opspilot.incident.integration.IncidentTicketReference;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 使用 PostgreSQL 保存故障工单本地投影的仓储实现。
 */
@Repository
public class JdbcIncidentTicketRepository implements IncidentTicketRepository {

    private static final String SELECT_COLUMNS = """
            id, project_id, source_approval_task_id, title, summary, service_name,
            status, created_by, delivery_mode, delivery_status, external_system,
            external_project_key, external_ticket_id, external_ticket_key,
            external_ticket_url, external_source_key, delivery_failure,
            delivered_at, created_at, updated_at
            """;

    private final JdbcTemplate jdbcTemplate;

    /**
     * 创建 JDBC 工单仓储。
     *
     * @param jdbcTemplate Spring JDBC 操作入口
     */
    public JdbcIncidentTicketRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 使用数据库唯一约束保证每个审批任务只预留一条工单记录。
     */
    @Override
    public IncidentTicket reserve(
            ApprovalTask task,
            String deliveryMode,
            String externalSystem,
            String externalProjectKey,
            String externalSourceKey,
            Instant now) {
        UUID ticketId = UUID.randomUUID();
        jdbcTemplate.update("""
                        INSERT INTO incident_ticket (
                            id, project_id, source_approval_task_id, title, summary,
                            service_name, status, created_by, delivery_mode,
                            delivery_status, external_system, external_project_key,
                            external_source_key, created_at, updated_at
                        ) VALUES (?, ?, ?, ?, ?, ?, 'OPEN', ?, ?, 'PENDING', ?, ?, ?, ?, ?)
                        ON CONFLICT (source_approval_task_id) DO NOTHING
                        """,
                ticketId,
                task.projectId(),
                task.id(),
                task.requestArguments().path("title").asText(),
                task.requestArguments().path("summary").asText(),
                task.requestArguments().path("service").asText(),
                task.requesterId(),
                deliveryMode,
                externalSystem,
                externalProjectKey,
                externalSourceKey,
                sqlTime(now),
                sqlTime(now));
        return findByApprovalTaskId(task.id())
                .orElseThrow(() -> new IllegalStateException("工单预留记录写入后无法读取"));
    }

    /**
     * 原子保存外部引用，并清除之前的失败摘要。
     */
    @Override
    public IncidentTicket markDelivered(
            UUID sourceApprovalTaskId,
            IncidentTicketReference reference,
            Instant now) {
        jdbcTemplate.update("""
                        UPDATE incident_ticket
                        SET delivery_status = 'DELIVERED',
                            external_system = ?,
                            external_project_key = ?,
                            external_ticket_id = ?,
                            external_ticket_key = ?,
                            external_ticket_url = ?,
                            delivery_failure = NULL,
                            delivered_at = ?,
                            updated_at = ?
                        WHERE source_approval_task_id = ?
                        """,
                reference.provider(),
                reference.externalProjectKey(),
                reference.externalId(),
                reference.externalKey(),
                reference.url(),
                sqlTime(now),
                sqlTime(now),
                sourceApprovalTaskId);
        return findByApprovalTaskId(sourceApprovalTaskId)
                .orElseThrow(() -> new IllegalStateException("工单交付状态更新后无法读取"));
    }

    /**
     * 保存可重试失败状态，不覆盖已经确认的外部工单引用。
     */
    @Override
    public void markFailed(UUID sourceApprovalTaskId, String safeFailure, Instant now) {
        jdbcTemplate.update("""
                        UPDATE incident_ticket
                        SET delivery_status = 'FAILED', delivery_failure = ?, updated_at = ?
                        WHERE source_approval_task_id = ? AND delivery_status <> 'DELIVERED'
                        """,
                safeFailure,
                sqlTime(now),
                sourceApprovalTaskId);
    }

    /**
     * 查询来源审批任务对应的唯一工单记录。
     */
    @Override
    public Optional<IncidentTicket> findByApprovalTaskId(UUID sourceApprovalTaskId) {
        List<IncidentTicket> tickets = jdbcTemplate.query(
                "SELECT " + SELECT_COLUMNS + " FROM incident_ticket WHERE source_approval_task_id = ?",
                this::mapRow,
                sourceApprovalTaskId);
        return tickets.stream().findFirst();
    }

    /**
     * 将数据库行转换为不可变工单投影。
     */
    private IncidentTicket mapRow(ResultSet resultSet, int rowNumber) throws SQLException {
        return new IncidentTicket(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("project_id", UUID.class),
                resultSet.getObject("source_approval_task_id", UUID.class),
                resultSet.getString("title"),
                resultSet.getString("summary"),
                resultSet.getString("service_name"),
                resultSet.getString("status"),
                resultSet.getObject("created_by", UUID.class),
                resultSet.getString("delivery_mode"),
                IncidentDeliveryStatus.valueOf(resultSet.getString("delivery_status")),
                resultSet.getString("external_system"),
                resultSet.getString("external_project_key"),
                resultSet.getString("external_ticket_id"),
                resultSet.getString("external_ticket_key"),
                resultSet.getString("external_ticket_url"),
                resultSet.getString("external_source_key"),
                resultSet.getString("delivery_failure"),
                resultSet.getObject("delivered_at", OffsetDateTime.class) == null
                        ? null
                        : resultSet.getObject("delivered_at", OffsetDateTime.class).toInstant(),
                resultSet.getObject("created_at", OffsetDateTime.class).toInstant(),
                resultSet.getObject("updated_at", OffsetDateTime.class).toInstant());
    }

    /**
     * 将业务 {@link Instant} 转换为 PostgreSQL JDBC 能稳定识别的带时区时间类型。
     *
     * @param instant UTC 时间点
     * @return UTC 偏移时间
     */
    private OffsetDateTime sqlTime(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
