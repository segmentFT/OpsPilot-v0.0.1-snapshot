package com.example.opspilot.knowledge.search;

import com.example.opspilot.knowledge.domain.KnowledgeIndexMetadata;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 使用 Spring JDBC、pgvector 和 pg_trgm 执行知识库多通道检索。
 *
 * <p>项目范围、服务范围和文档状态都在 SQL 中再次校验。即使上层授权逻辑出现误用，
 * 仓储层也不会返回其他项目或尚未完成导入的文本块。</p>
 */
@Repository
public class JdbcKnowledgeSearchRepository implements KnowledgeSearchRepository {

    private final JdbcTemplate jdbcTemplate;

    /**
     * 创建知识库检索仓储。
     *
     * @param jdbcTemplate Spring JDBC 操作入口
     */
    public JdbcKnowledgeSearchRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 使用 pgvector 的余弦距离运算符检索候选文本块。
     *
     * <p>pgvector 的余弦距离为 {@code 1 - 相似度}，因此 SQL 同时使用距离完成 HNSW
     * 排序，并使用相似度阈值过滤低质量候选。向量以字面量参数绑定，避免拼接用户输入。</p>
     *
     * @param projectId 项目唯一标识
     * @param serviceId 可选服务唯一标识
     * @param queryEmbedding 用户问题向量
     * @param candidateLimit 候选数量上限
     * @param similarityThreshold 最低相似度
     * @param indexMetadata 当前模型和索引规则版本
     * @return 相似度倒序排列的候选结果
     */
    @Override
    public List<KnowledgeSearchCandidate> searchVector(
            UUID projectId,
            UUID serviceId,
            float[] queryEmbedding,
            int candidateLimit,
            double similarityThreshold,
            KnowledgeIndexMetadata indexMetadata) {
        String vector = vectorLiteral(queryEmbedding);
        String sql = """
                SELECT c.id AS chunk_id,
                       c.document_id,
                       d.project_id,
                       d.service_id,
                       d.name AS document_name,
                       d.content_type,
                       c.chunk_index,
                       c.content,
                       1 - (c.embedding <=> ?::vector) AS similarity,
                       0::double precision AS keyword_score,
                       c.embedding::text AS embedding_text,
                       d.embedding_model,
                       d.embedding_version,
                       d.index_version
                FROM kb_document_chunk c
                INNER JOIN kb_document d ON d.id = c.document_id
                WHERE d.project_id = ?
                  AND d.status = 'READY'
                  AND d.embedding_model = ?
                  AND d.embedding_version = ?
                  AND d.index_version = ?
                  AND c.embedding IS NOT NULL
                  AND (CAST(? AS uuid) IS NULL OR d.service_id = CAST(? AS uuid))
                  AND 1 - (c.embedding <=> ?::vector) >= ?
                ORDER BY c.embedding <=> ?::vector, c.document_id, c.chunk_index
                LIMIT ?
                """;
        return jdbcTemplate.query(
                sql,
                this::mapCandidate,
                vector,
                projectId,
                indexMetadata.embeddingModel(),
                indexMetadata.embeddingVersion(),
                indexMetadata.indexVersion(),
                serviceId,
                serviceId,
                vector,
                similarityThreshold,
                vector,
                candidateLimit);
    }

    /**
     * 使用受限关键词列表查询文档内容和文件名。
     *
     * <p>查询通过 PostgreSQL 数组参数传递关键词，所有条件仍由预编译语句绑定。每个命中词按
     * 字符长度赋权，较长的异常类名、配置键和中文短语比常见短词贡献更高。迁移脚本建立的
     * trigram GIN 索引可以为 {@code ILIKE} 子串匹配提供加速。</p>
     *
     * @param projectId 项目唯一标识
     * @param serviceId 可选服务唯一标识
     * @param keywordTerms 已规范化的关键词列表
     * @param candidateLimit 候选数量上限
     * @param indexMetadata 当前模型和索引规则版本
     * @return 按关键词覆盖率倒序排列的候选结果
     */
    @Override
    public List<KnowledgeSearchCandidate> searchKeyword(
            UUID projectId,
            UUID serviceId,
            List<String> keywordTerms,
            int candidateLimit,
            KnowledgeIndexMetadata indexMetadata) {
        if (keywordTerms == null || keywordTerms.isEmpty() || candidateLimit <= 0) {
            return List.of();
        }
        String sql = """
                WITH query_terms AS (
                    SELECT lower(term) AS term,
                           replace(replace(replace(lower(term), chr(92), chr(92) || chr(92)),
                                           '%', chr(92) || '%'), '_', chr(92) || '_') AS pattern,
                           greatest(char_length(term), 1)::double precision AS weight
                    FROM unnest(CAST(? AS text[])) AS term
                ), scored AS (
                    SELECT c.id AS chunk_id,
                           c.document_id,
                           d.project_id,
                           d.service_id,
                           d.name AS document_name,
                           d.content_type,
                           c.chunk_index,
                           c.content,
                           0::double precision AS similarity,
                           c.embedding::text AS embedding_text,
                           d.embedding_model,
                           d.embedding_version,
                           d.index_version,
                           sum(t.weight) /
                               nullif((SELECT sum(weight) FROM query_terms), 0) AS keyword_score
                    FROM kb_document d
                    INNER JOIN kb_document_chunk c ON d.id = c.document_id
                    INNER JOIN query_terms t
                        ON c.content ILIKE ('%' || t.pattern || '%') ESCAPE chr(92)
                        OR d.name ILIKE ('%' || t.pattern || '%') ESCAPE chr(92)
                    WHERE d.project_id = ?
                      AND d.status = 'READY'
                      AND d.embedding_model = ?
                      AND d.embedding_version = ?
                      AND d.index_version = ?
                      AND c.embedding IS NOT NULL
                      AND (CAST(? AS uuid) IS NULL OR d.service_id = CAST(? AS uuid))
                    GROUP BY c.id, c.document_id, d.project_id, d.service_id, d.name,
                             d.content_type, c.chunk_index, c.content, c.embedding,
                             d.embedding_model, d.embedding_version, d.index_version
                )
                SELECT *
                FROM scored
                WHERE keyword_score > 0
                ORDER BY keyword_score DESC, document_id, chunk_index
                LIMIT ?
                """;
        return jdbcTemplate.query(connection -> {
            PreparedStatement statement = connection.prepareStatement(sql);
            Array termsArray = connection.createArrayOf("text", keywordTerms.toArray(String[]::new));
            statement.setArray(1, termsArray);
            statement.setObject(2, projectId);
            statement.setString(3, indexMetadata.embeddingModel());
            statement.setString(4, indexMetadata.embeddingVersion());
            statement.setString(5, indexMetadata.indexVersion());
            statement.setObject(6, serviceId);
            statement.setObject(7, serviceId);
            statement.setInt(8, candidateLimit);
            return statement;
        }, this::mapCandidate);
    }

    /**
     * 将 JDBC 查询结果映射为内部候选对象。
     *
     * @param resultSet JDBC 结果集
     * @param rowNumber 当前行号
     * @return 候选结果
     * @throws SQLException 读取数据库字段失败时抛出
     */
    private KnowledgeSearchCandidate mapCandidate(ResultSet resultSet, int rowNumber) throws SQLException {
        return new KnowledgeSearchCandidate(
                resultSet.getObject("chunk_id", UUID.class),
                resultSet.getObject("document_id", UUID.class),
                resultSet.getObject("project_id", UUID.class),
                resultSet.getObject("service_id", UUID.class),
                resultSet.getString("document_name"),
                resultSet.getString("content_type"),
                resultSet.getInt("chunk_index"),
                resultSet.getString("content"),
                resultSet.getDouble("similarity"),
                parseVectorLiteral(resultSet.getString("embedding_text")),
                resultSet.getDouble("keyword_score"),
                Math.max(resultSet.getDouble("similarity"), resultSet.getDouble("keyword_score")),
                resultSet.getDouble("keyword_score") > 0D
                        ? List.of(KnowledgeRetrievalSource.KEYWORD)
                        : List.of(KnowledgeRetrievalSource.VECTOR),
                resultSet.getString("embedding_model"),
                resultSet.getString("embedding_version"),
                resultSet.getString("index_version"));
    }

    /**
     * 将浮点数组序列化为 pgvector 接受的向量字面量。
     *
     * @param vector 固定维度的用户问题向量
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

    /**
     * 将 PostgreSQL 返回的向量文本解析为浮点数组，供服务层执行重排。
     *
     * @param literal PostgreSQL 向量文本
     * @return 浮点数组
     * @throws SQLException 向量文本为空或格式错误时抛出
     */
    private float[] parseVectorLiteral(String literal) throws SQLException {
        if (literal == null || literal.length() < 2
                || literal.charAt(0) != '['
                || literal.charAt(literal.length() - 1) != ']') {
            throw new SQLException("数据库返回的向量格式不正确");
        }
        String body = literal.substring(1, literal.length() - 1).trim();
        if (body.isEmpty()) {
            return new float[0];
        }
        String[] values = body.split(",");
        List<Float> parsed = new ArrayList<>(values.length);
        try {
            for (String value : values) {
                parsed.add(Float.parseFloat(value.trim()));
            }
        } catch (NumberFormatException exception) {
            throw new SQLException("数据库返回的向量包含非法数字", exception);
        }
        float[] vector = new float[parsed.size()];
        for (int index = 0; index < parsed.size(); index++) {
            vector[index] = parsed.get(index);
        }
        return vector;
    }
}
