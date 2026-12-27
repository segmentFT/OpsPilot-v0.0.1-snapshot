package com.example.opspilot.conversation.repository;

import com.example.opspilot.conversation.domain.Conversation;
import com.example.opspilot.conversation.domain.ConversationMessage;
import com.example.opspilot.conversation.domain.ConversationMessageRole;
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
 * 基于 Spring JDBC 的会话仓储实现。
 *
 * <p>消息正文使用数据库 TEXT 保存。服务层会在写入前限制长度，避免异常请求
 * 无限增大会话记录并影响后续上下文组装。</p>
 */
@Repository
public class JdbcConversationRepository implements ConversationRepository {

    private static final String CONVERSATION_COLUMNS = """
            id, owner_id, project_id, service_id, created_at, updated_at,
            title, archived_at, deleted_at
            """;
    private static final String MESSAGE_COLUMNS = """
            id, conversation_id, role, content, created_at
            """;

    private final JdbcTemplate jdbcTemplate;
    private final RowMapper<Conversation> conversationRowMapper = this::mapConversation;
    private final RowMapper<ConversationMessage> messageRowMapper = this::mapMessage;

    /**
     * 创建 JDBC 会话仓储。
     *
     * @param jdbcTemplate Spring JDBC 操作入口
     */
    public JdbcConversationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 插入会话元数据。
     *
     * @param conversation 待保存会话
     */
    @Override
    public void create(Conversation conversation) {
        jdbcTemplate.update("""
                        INSERT INTO conversation (
                            id, owner_id, project_id, service_id, created_at, updated_at,
                            title, archived_at, deleted_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                conversation.id(),
                conversation.ownerId(),
                conversation.projectId(),
                conversation.serviceId(),
                timestamp(conversation.createdAt()),
                timestamp(conversation.updatedAt()),
                conversation.title(),
                timestamp(conversation.archivedAt()),
                timestamp(conversation.deletedAt()));
    }

    /**
     * 按唯一标识读取会话。
     *
     * @param conversationId 会话标识
     * @return 可选会话快照
     */
    @Override
    public Optional<Conversation> findById(UUID conversationId) {
        return jdbcTemplate.query(
                        "SELECT " + CONVERSATION_COLUMNS
                                + " FROM conversation WHERE id = ? AND deleted_at IS NULL",
                        conversationRowMapper,
                        conversationId)
                .stream()
                .findFirst();
    }

    /**
     * 查询用户在项目中最近活跃的会话。
     *
     * @param ownerId 会话创建者
     * @param projectId 项目标识
     * @param limit 最大返回数量
     * @return 会话列表
     */
    @Override
    public List<Conversation> findRecentByOwnerAndProject(UUID ownerId, UUID projectId, int limit) {
        return jdbcTemplate.query("""
                        SELECT %s FROM conversation
                        WHERE owner_id = ? AND project_id = ? AND deleted_at IS NULL
                        ORDER BY updated_at DESC
                        LIMIT ?
                        """.formatted(CONVERSATION_COLUMNS),
                conversationRowMapper,
                ownerId,
                projectId,
                limit);
    }

    /**
     * 插入一条消息。
     *
     * @param message 待保存消息
     */
    @Override
    public void appendMessage(ConversationMessage message) {
        jdbcTemplate.update("""
                        INSERT INTO conversation_message (
                            id, conversation_id, role, content, created_at
                        ) VALUES (?, ?, ?, ?, ?)
                        """,
                message.id(),
                message.conversationId(),
                message.role().name(),
                message.content(),
                timestamp(message.createdAt()));
    }

    /**
     * 按创建时间读取会话消息。
     *
     * @param conversationId 会话标识
     * @param limit 最大返回数量
     * @return 正序消息列表
     */
    @Override
    public List<ConversationMessage> findMessages(UUID conversationId, int limit) {
        return jdbcTemplate.query("""
                        SELECT %s FROM conversation_message
                        WHERE conversation_id = ?
                        ORDER BY created_at ASC, id ASC
                        LIMIT ?
                        """.formatted(MESSAGE_COLUMNS),
                messageRowMapper,
                conversationId,
                limit);
    }

    /**
     * 更新会话最近活动时间。
     *
     * @param conversationId 会话标识
     * @param updatedAt 最近活动时间
     */
    @Override
    public void touch(UUID conversationId, Instant updatedAt) {
        jdbcTemplate.update(
                "UPDATE conversation SET updated_at = ? WHERE id = ?",
                timestamp(updatedAt),
                conversationId);
    }

    /**
     * 持久化会话标题和最近活动时间。
     *
     * @param conversationId 会话标识
     * @param title 会话标题
     * @param updatedAt 更新时间
     */
    @Override
    public void updateTitle(UUID conversationId, String title, Instant updatedAt) {
        jdbcTemplate.update(
                "UPDATE conversation SET title = ?, updated_at = ? WHERE id = ? AND deleted_at IS NULL",
                title,
                timestamp(updatedAt),
                conversationId);
    }

    /**
     * 持久化归档或取消归档操作。
     *
     * @param conversationId 会话标识
     * @param archivedAt 归档时间；空值表示取消归档
     * @param updatedAt 更新时间
     */
    @Override
    public void updateArchive(UUID conversationId, Instant archivedAt, Instant updatedAt) {
        jdbcTemplate.update(
                "UPDATE conversation SET archived_at = ?, updated_at = ? WHERE id = ? AND deleted_at IS NULL",
                timestamp(archivedAt),
                timestamp(updatedAt),
                conversationId);
    }

    /**
     * 持久化会话软删除标记。
     *
     * @param conversationId 会话标识
     * @param deletedAt 删除时间
     * @param updatedAt 更新时间
     */
    @Override
    public void softDelete(UUID conversationId, Instant deletedAt, Instant updatedAt) {
        jdbcTemplate.update(
                "UPDATE conversation SET deleted_at = ?, updated_at = ? WHERE id = ? AND deleted_at IS NULL",
                timestamp(deletedAt),
                timestamp(updatedAt),
                conversationId);
    }

    /**
     * 将会话结果行转换为领域快照。
     *
     * @param resultSet JDBC 结果集
     * @param rowNumber 当前行号
     * @return 会话快照
     * @throws SQLException 读取字段失败时抛出
     */
    private Conversation mapConversation(ResultSet resultSet, int rowNumber) throws SQLException {
        return new Conversation(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("owner_id", UUID.class),
                resultSet.getObject("project_id", UUID.class),
                resultSet.getObject("service_id", UUID.class),
                instant(resultSet.getTimestamp("created_at")),
                instant(resultSet.getTimestamp("updated_at")),
                resultSet.getString("title"),
                instant(resultSet.getTimestamp("archived_at")),
                instant(resultSet.getTimestamp("deleted_at")));
    }

    /**
     * 将消息结果行转换为领域快照。
     *
     * @param resultSet JDBC 结果集
     * @param rowNumber 当前行号
     * @return 消息快照
     * @throws SQLException 读取字段失败时抛出
     */
    private ConversationMessage mapMessage(ResultSet resultSet, int rowNumber) throws SQLException {
        return new ConversationMessage(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("conversation_id", UUID.class),
                ConversationMessageRole.valueOf(resultSet.getString("role")),
                resultSet.getString("content"),
                instant(resultSet.getTimestamp("created_at")));
    }

    /**
     * 将 Instant 转换为 JDBC 时间戳。
     *
     * @param value 时间点
     * @return JDBC 时间戳
     */
    private Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    /**
     * 将 JDBC 时间戳转换为 Instant。
     *
     * @param value JDBC 时间戳
     * @return 时间点；空值返回 null
     */
    private Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
