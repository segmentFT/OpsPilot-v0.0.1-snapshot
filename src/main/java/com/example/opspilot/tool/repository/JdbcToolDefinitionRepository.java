package com.example.opspilot.tool.repository;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.tool.ToolOperationType;
import com.example.opspilot.tool.domain.ToolDefinition;
import com.example.opspilot.tool.domain.ToolRiskLevel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/**
 * 基于 Spring JDBC 的工具定义仓储实现。
 *
 * <p>输入参数 Schema 使用 PostgreSQL JSONB 存储，读取时转换为 JSON 文本返回给应用层。
 * 仓储不会把工具调用参数或外部系统响应写入工具定义表。</p>
 */
@Repository
public class JdbcToolDefinitionRepository implements ToolDefinitionRepository {

    private static final String COLUMNS = """
            id, name, display_name, description, input_schema, operation_type,
            required_permission, risk_level, timeout_ms, enabled, created_at, updated_at
            """;

    private final JdbcTemplate jdbcTemplate;
    private final RowMapper<ToolDefinition> rowMapper = this::mapRow;

    /**
     * 创建工具定义 JDBC 仓储。
     *
     * @param jdbcTemplate Spring JDBC 操作入口
     */
    public JdbcToolDefinitionRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 按工具稳定名称查询工具定义。
     *
     * @param name 工具稳定名称
     * @return 工具存在时返回定义
     */
    @Override
    public Optional<ToolDefinition> findByName(String name) {
        return jdbcTemplate.query(
                        "SELECT " + COLUMNS + " FROM tool_definition WHERE name = ?",
                        rowMapper,
                        name)
                .stream()
                .findFirst();
    }

    /**
     * 查询全部工具定义并按稳定名称排序。
     *
     * @return 工具定义列表
     */
    @Override
    public List<ToolDefinition> findAll() {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM tool_definition ORDER BY name",
                rowMapper);
    }

    /**
     * 查询当前允许 Agent 发现和调用的工具。
     *
     * @return 启用的工具定义列表
     */
    @Override
    public List<ToolDefinition> findEnabled() {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM tool_definition WHERE enabled = TRUE ORDER BY name",
                rowMapper);
    }

    /**
     * 使用工具名称幂等保存定义。
     *
     * @param definition 待保存的工具定义
     */
    @Override
    public void save(ToolDefinition definition) {
        jdbcTemplate.update("""
                        INSERT INTO tool_definition (
                            id, name, display_name, description, input_schema, operation_type,
                            required_permission, risk_level, timeout_ms, enabled, created_at, updated_at
                        ) VALUES (?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT (name) DO UPDATE SET
                            display_name = EXCLUDED.display_name,
                            description = EXCLUDED.description,
                            input_schema = EXCLUDED.input_schema,
                            operation_type = EXCLUDED.operation_type,
                            required_permission = EXCLUDED.required_permission,
                            risk_level = EXCLUDED.risk_level,
                            timeout_ms = EXCLUDED.timeout_ms,
                            enabled = EXCLUDED.enabled,
                            updated_at = EXCLUDED.updated_at
                        """,
                definition.id(),
                definition.name(),
                definition.displayName(),
                definition.description(),
                definition.inputSchema(),
                definition.operationType().name(),
                definition.requiredPermission().name(),
                definition.riskLevel().name(),
                definition.timeoutMillis(),
                definition.enabled(),
                Timestamp.from(definition.createdAt()),
                Timestamp.from(definition.updatedAt()));
    }

    /**
     * 将数据库结果行转换为工具定义领域对象。
     *
     * @param resultSet JDBC 结果集
     * @param rowNumber 当前结果行号
     * @return 工具定义
     * @throws SQLException 读取数据库字段失败时抛出
     */
    private ToolDefinition mapRow(ResultSet resultSet, int rowNumber) throws SQLException {
        return new ToolDefinition(
                resultSet.getObject("id", java.util.UUID.class),
                resultSet.getString("name"),
                resultSet.getString("display_name"),
                resultSet.getString("description"),
                resultSet.getString("input_schema"),
                ToolOperationType.valueOf(resultSet.getString("operation_type")),
                PermissionCode.valueOf(resultSet.getString("required_permission")),
                ToolRiskLevel.valueOf(resultSet.getString("risk_level")),
                resultSet.getLong("timeout_ms"),
                resultSet.getBoolean("enabled"),
                toInstant(resultSet.getTimestamp("created_at")),
                toInstant(resultSet.getTimestamp("updated_at")));
    }

    /**
     * 将 JDBC 时间戳转换为领域层使用的时间点。
     *
     * @param timestamp JDBC 时间戳
     * @return 时间点；数据库值为空时返回 {@code null}
     */
    private java.time.Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
