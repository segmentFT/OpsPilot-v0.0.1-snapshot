package com.example.opspilot.knowledge.repository;

import com.example.opspilot.knowledge.domain.DocumentChunk;
import com.example.opspilot.knowledge.domain.DocumentStatus;
import com.example.opspilot.knowledge.domain.KnowledgeDocument;
import com.example.opspilot.knowledge.domain.KnowledgeIndexMetadata;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 使用 Spring JDBC 和 PostgreSQL pgvector 保存知识文档的仓储实现。
 */
@Repository
public class JdbcKnowledgeDocumentRepository implements KnowledgeDocumentRepository {

    private static final String DOCUMENT_COLUMNS = """
            id, project_id, service_id, name, content_type, status, storage_key,
            failure_reason, file_size, checksum_sha256, created_by, chunk_count,
            embedding_model, embedding_version, index_version,
            created_at, updated_at, processed_at
            """;

    private final JdbcTemplate jdbcTemplate;
    private final RowMapper<KnowledgeDocument> documentRowMapper = this::mapDocument;

    /**
     * 创建 JDBC 知识文档仓储。
     *
     * @param jdbcTemplate Spring JDBC 操作入口
     */
    public JdbcKnowledgeDocumentRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 插入一条待处理文档记录。
     *
     * @param document 文档元数据
     */
    @Override
    public void create(KnowledgeDocument document) {
        jdbcTemplate.update("""
                        INSERT INTO kb_document (
                            id, project_id, service_id, name, content_type, status, storage_key,
                            failure_reason, file_size, checksum_sha256, created_by, chunk_count,
                            embedding_model, embedding_version, index_version,
                            created_at, updated_at, processed_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                document.id(),
                document.projectId(),
                document.serviceId(),
                document.name(),
                document.contentType(),
                document.status().name(),
                document.storageKey(),
                document.failureReason(),
                document.fileSize(),
                document.checksumSha256(),
                document.createdBy(),
                document.chunkCount(),
                document.embeddingModel(),
                document.embeddingVersion(),
                document.indexVersion(),
                Timestamp.from(document.createdAt()),
                Timestamp.from(document.updatedAt()),
                document.processedAt() == null ? null : Timestamp.from(document.processedAt()));
    }

    /**
     * 按唯一标识查询文档。
     *
     * @param documentId 文档唯一标识
     * @return 可选文档结果
     */
    @Override
    public Optional<KnowledgeDocument> findById(UUID documentId) {
        return jdbcTemplate.query(
                        "SELECT " + DOCUMENT_COLUMNS + " FROM kb_document WHERE id = ?",
                        documentRowMapper,
                        documentId)
                .stream()
                .findFirst();
    }

    /**
     * 按项目和文档唯一标识查询文档。
     *
     * @param projectId 项目唯一标识
     * @param documentId 文档唯一标识
     * @return 可选文档结果
     */
    @Override
    public Optional<KnowledgeDocument> findByProjectIdAndId(UUID projectId, UUID documentId) {
        return jdbcTemplate.query(
                        "SELECT " + DOCUMENT_COLUMNS + " FROM kb_document WHERE project_id = ? AND id = ?",
                        documentRowMapper,
                        projectId,
                        documentId)
                .stream()
                .findFirst();
    }

    /**
     * 查询项目最近创建的文档。
     *
     * @param projectId 项目唯一标识
     * @param limit 最大返回数量
     * @return 文档列表
     */
    @Override
    public List<KnowledgeDocument> findRecentByProjectId(UUID projectId, int limit) {
        return jdbcTemplate.query(
                "SELECT " + DOCUMENT_COLUMNS
                        + " FROM kb_document WHERE project_id = ? ORDER BY created_at DESC LIMIT ?",
                documentRowMapper,
                projectId,
                limit);
    }

    /**
     * 查询服务与项目的归属关系。
     *
     * @param projectId 项目唯一标识
     * @param serviceId 服务唯一标识
     * @return 服务属于项目时返回 {@code true}
     */
    @Override
    public boolean serviceBelongsToProject(UUID projectId, UUID serviceId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM service WHERE id = ? AND project_id = ?",
                Integer.class,
                serviceId,
                projectId);
        return count != null && count > 0;
    }

    /**
     * 使用条件更新原子领取待处理任务。
     *
     * @param documentId 文档唯一标识
     * @return 更新一行时返回 {@code true}
     */
    @Override
    public boolean claimForProcessing(UUID documentId) {
        return jdbcTemplate.update("""
                UPDATE kb_document
                SET status = 'PROCESSING', failure_reason = NULL, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'PENDING'
                """, documentId) == 1;
    }

    /**
     * 将失败文档重置为待处理状态。
     *
     * @param documentId 文档唯一标识
     * @return 更新一行时返回 {@code true}
     */
    @Override
    public boolean resetFailedForRetry(UUID documentId) {
        return jdbcTemplate.update("""
                UPDATE kb_document
                SET status = 'PENDING', failure_reason = NULL, processed_at = NULL, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'FAILED'
                """, documentId) == 1;
    }

    /**
     * 将已完成或失败的文档重新放入导入状态机，供新索引版本重新处理。
     *
     * @param documentId 文档唯一标识
     * @return 状态符合要求且成功更新时返回 {@code true}
     */
    @Override
    public boolean resetForReindex(UUID documentId) {
        return jdbcTemplate.update("""
                UPDATE kb_document
                SET status = 'PENDING', failure_reason = NULL, chunk_count = 0,
                    processed_at = NULL, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status IN ('READY', 'FAILED')
                """, documentId) == 1;
    }

    /**
     * 删除旧文本块、批量写入新向量，并在同一事务中更新文档状态。
     *
     * @param documentId 文档唯一标识
     * @param chunks 完整文本块列表
     * @param indexMetadata 当前向量模型和索引规则版本
     */
    @Override
    @Transactional
    public void replaceChunksAndMarkReady(
            UUID documentId,
            List<DocumentChunk> chunks,
            KnowledgeIndexMetadata indexMetadata) {
        jdbcTemplate.update("DELETE FROM kb_document_chunk WHERE document_id = ?", documentId);
        jdbcTemplate.batchUpdate("""
                INSERT INTO kb_document_chunk (
                    id, document_id, chunk_index, content, embedding, metadata_json, created_at
                ) VALUES (?, ?, ?, ?, ?::vector, ?::jsonb, CURRENT_TIMESTAMP)
                """, new BatchPreparedStatementSetter() {
            /**
             * 将一个文本块绑定到批量插入语句。
             *
             * @param statement JDBC 预编译语句
             * @param index 当前批次索引
             * @throws SQLException 参数绑定失败时抛出
             */
            @Override
            public void setValues(PreparedStatement statement, int index) throws SQLException {
                DocumentChunk chunk = chunks.get(index);
                statement.setObject(1, chunk.id());
                statement.setObject(2, chunk.documentId());
                statement.setInt(3, chunk.chunkIndex());
                statement.setString(4, chunk.content());
                statement.setString(5, vectorLiteral(chunk.embedding()));
                statement.setString(6, chunk.metadataJson());
            }

            /**
             * 返回本次批量插入的文本块数量。
             *
             * @return 文本块数量
             */
            @Override
            public int getBatchSize() {
                return chunks.size();
            }
        });
        int updated = jdbcTemplate.update("""
                UPDATE kb_document
                SET status = 'READY', chunk_count = ?, failure_reason = NULL,
                    embedding_model = ?, embedding_version = ?, index_version = ?,
                    processed_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'PROCESSING'
                """,
                chunks.size(),
                indexMetadata.embeddingModel(),
                indexMetadata.embeddingVersion(),
                indexMetadata.indexVersion(),
                documentId);
        if (updated != 1) {
            throw new IllegalStateException("文档状态已变化，无法提交向量索引");
        }
    }

    /**
     * 保存安全失败摘要并记录处理结束时间。
     *
     * @param documentId 文档唯一标识
     * @param safeFailureReason 安全失败摘要
     */
    @Override
    public void markFailed(UUID documentId, String safeFailureReason) {
        String boundedReason = safeFailureReason.length() > 1000
                ? safeFailureReason.substring(0, 1000)
                : safeFailureReason;
        jdbcTemplate.update("""
                UPDATE kb_document
                SET status = 'FAILED', failure_reason = ?, chunk_count = 0,
                    processed_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status <> 'READY'
                """, boundedReason, documentId);
    }

    /**
     * 将数据库结果行映射为知识文档对象。
     *
     * @param resultSet JDBC 结果集
     * @param rowNumber 当前行号
     * @return 知识文档对象
     * @throws SQLException 字段读取失败时抛出
     */
    private KnowledgeDocument mapDocument(ResultSet resultSet, int rowNumber) throws SQLException {
        return new KnowledgeDocument(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("project_id", UUID.class),
                resultSet.getObject("service_id", UUID.class),
                resultSet.getString("name"),
                resultSet.getString("content_type"),
                DocumentStatus.valueOf(resultSet.getString("status")),
                resultSet.getString("storage_key"),
                resultSet.getString("failure_reason"),
                resultSet.getLong("file_size"),
                resultSet.getString("checksum_sha256"),
                resultSet.getObject("created_by", UUID.class),
                resultSet.getInt("chunk_count"),
                resultSet.getString("embedding_model"),
                resultSet.getString("embedding_version"),
                resultSet.getString("index_version"),
                toInstant(resultSet.getTimestamp("created_at")),
                toInstant(resultSet.getTimestamp("updated_at")),
                toInstant(resultSet.getTimestamp("processed_at")));
    }

    /**
     * 将可空 JDBC 时间戳转换为 Instant。
     *
     * @param timestamp JDBC 时间戳
     * @return 对应时间点；数据库值为空时返回 {@code null}
     */
    private Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    /**
     * 将浮点数组序列化为 pgvector 接受的向量字面量。
     *
     * @param vector 固定维度向量
     * @return 形如 {@code [0.1,-0.2]} 的向量文本
     */
    private String vectorLiteral(float[] vector) {
        StringBuilder literal = new StringBuilder(vector.length * 8).append('[');
        for (int index = 0; index < vector.length; index++) {
            if (index > 0) {
                literal.append(',');
            }
            literal.append(Float.toString(vector[index]));
        }
        return literal.append(']').toString();
    }
}
