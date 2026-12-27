package com.example.opspilot.knowledge.web;

import com.example.opspilot.OpsPilotApplication;
import com.example.opspilot.auth.web.CreateUserRequest;
import com.example.opspilot.auth.web.LoginRequest;
import com.example.opspilot.knowledge.embedding.DocumentEmbeddingService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 知识文档从鉴权上传到 pgvector 索引写入的 PostgreSQL 集成测试。
 *
 * <p>测试使用真实 pgvector PostgreSQL 17 容器执行全部 Flyway 迁移，并通过本地异步队列完成 Markdown 导入。</p>
 */
@Testcontainers
@SpringBootTest(classes = OpsPilotApplication.class)
@AutoConfigureMockMvc
class KnowledgeImportIntegrationTests {

    private static final String ADMIN_USERNAME = "knowledge-admin";
    private static final String ADMIN_PASSWORD = "knowledge-admin-password-2026";
    private static final String DEVELOPER_USERNAME = "knowledge-developer";
    private static final String DEVELOPER_PASSWORD = "knowledge-developer-password-2026";
    private static final String TEST_EMBEDDING_MODEL = "hashing-character-ngram";

    /** 使用与开发环境一致的 pgvector PostgreSQL 17 镜像验证向量字段和 HNSW 索引。 */
    @Container
    private static final PostgreSQLContainer<?> POSTGRESQL = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg17")
                    .asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("opspilot")
            .withUsername("opspilot")
            .withPassword("opspilot_knowledge_test_password");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** 用于为检索测试生成与导入阶段一致的问题向量。 */
    @Autowired
    private DocumentEmbeddingService embeddingService;

    /**
     * 注册容器数据库、隔离文件目录和测试专用管理员配置。
     *
     * @param registry Spring 测试动态属性注册器
     */
    @DynamicPropertySource
    static void registerApplicationProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRESQL::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRESQL::getUsername);
        registry.add("spring.datasource.password", POSTGRESQL::getPassword);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.data.redis.repositories.enabled", () -> "false");
        registry.add("management.health.redis.enabled", () -> "false");
        registry.add("opspilot.security.jwt.issuer", () -> "opspilot-knowledge-test");
        registry.add(
                "opspilot.security.jwt.secret",
                () -> "opspilot-knowledge-integration-secret-more-than-32-bytes");
        registry.add("opspilot.security.bootstrap-admin.enabled", () -> "true");
        registry.add("opspilot.security.bootstrap-admin.username", () -> ADMIN_USERNAME);
        registry.add("opspilot.security.bootstrap-admin.password", () -> ADMIN_PASSWORD);
        registry.add("opspilot.knowledge.storage-root", () -> "target/knowledge-integration");
        registry.add("opspilot.knowledge.import-mode", () -> "local");
        registry.add("opspilot.knowledge.embedding.mode", () -> "hashing");
    }

    /**
     * 验证开发者上传 Markdown 后，后台任务能够生成 1536 维向量并通过状态接口返回就绪结果。
     *
     * @throws Exception HTTP 调用、JSON 解析或异步等待失败时抛出
     */
    @Test
    void shouldImportMarkdownIntoPgVector() throws Exception {
        UUID projectId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO project (id, name, status) VALUES (?, ?, 'ACTIVE')",
                projectId,
                "知识库集成测试项目");
        String adminToken = loginAndGetToken(ADMIN_USERNAME, ADMIN_PASSWORD);
        UUID developerId = createDeveloper(adminToken);
        assignDeveloperRole(adminToken, projectId, developerId);
        String developerToken = loginAndGetToken(DEVELOPER_USERNAME, DEVELOPER_PASSWORD);

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "payment-runbook.md",
                "text/markdown",
                ("# 支付服务故障手册\n\n"
                        + "当接口出现大量 502 时，先检查网关超时和数据库连接池使用率。\n\n"
                        + "如果活跃连接数达到上限，应检查慢 SQL 和连接泄漏。").getBytes(StandardCharsets.UTF_8));
        String uploadBody = mockMvc.perform(multipart(
                                "/api/v1/projects/{projectId}/knowledge/documents",
                                projectId)
                        .file(file)
                        .header("Authorization", bearer(developerToken)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.contentType").value("text/markdown"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID documentId = UUID.fromString(
                objectMapper.readTree(uploadBody).path("data").path("id").asText());

        waitUntilReady(documentId, Duration.ofSeconds(10));

        Integer chunkCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM kb_document_chunk WHERE document_id = ?",
                Integer.class,
                documentId);
        Integer dimensions = jdbcTemplate.queryForObject(
                "SELECT vector_dims(embedding) FROM kb_document_chunk WHERE document_id = ? LIMIT 1",
                Integer.class,
                documentId);
        assertThat(chunkCount).isNotNull().isPositive();
        assertThat(dimensions).isEqualTo(1536);

        String indexVersion = jdbcTemplate.queryForObject(
                "SELECT index_version FROM kb_document WHERE id = ?",
                String.class,
                documentId);
        assertThat(indexVersion).isEqualTo("knowledge-v2");

        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/knowledge/documents/{documentId}",
                                projectId,
                                documentId)
                        .header("Authorization", bearer(developerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("READY"))
                .andExpect(jsonPath("$.data.chunkCount").value(chunkCount))
                .andExpect(jsonPath("$.data.embeddingModel").value(TEST_EMBEDDING_MODEL))
                .andExpect(jsonPath("$.data.embeddingVersion").value("v1"))
                .andExpect(jsonPath("$.data.indexVersion").value("knowledge-v2"));

        jdbcTemplate.update("""
                UPDATE kb_document
                SET embedding_model = 'legacy-unknown', embedding_version = 'legacy', index_version = 'legacy'
                WHERE id = ?
                """, documentId);
        mockMvc.perform(post(
                                "/api/v1/projects/{projectId}/knowledge/documents/{documentId}/reindex",
                                projectId,
                                documentId)
                        .header("Authorization", bearer(adminToken)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value(org.hamcrest.Matchers.anyOf(
                        org.hamcrest.Matchers.is("PENDING"),
                        org.hamcrest.Matchers.is("PROCESSING"),
                        org.hamcrest.Matchers.is("READY"))));
        waitUntilReady(documentId, Duration.ofSeconds(10));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT index_version FROM kb_document WHERE id = ?",
                String.class,
                documentId)).isEqualTo("knowledge-v2");
    }

    /**
     * 验证项目范围、就绪状态、向量阈值和引用字段能够共同完成语义检索。
     *
     * @throws Exception 数据库写入、HTTP 调用或 JSON 断言失败时抛出
     */
    @Test
    void shouldSearchReadyKnowledgeChunksAndReturnCitation() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID adminId = jdbcTemplate.queryForObject(
                "SELECT id FROM sys_user WHERE username = ?",
                UUID.class,
                ADMIN_USERNAME);
        String query = "支付服务连接池耗尽如何处理";
        float[] embedding = embeddingService.embed(List.of(query)).getFirst();
        jdbcTemplate.update(
                "INSERT INTO project (id, name, status) VALUES (?, ?, 'ACTIVE')",
                projectId,
                "知识库检索测试项目-" + projectId);
        jdbcTemplate.update(
                """
                INSERT INTO kb_document (
                    id, project_id, service_id, name, content_type, status, storage_key,
                    failure_reason, file_size, checksum_sha256, created_by, chunk_count,
                    embedding_model, embedding_version, index_version, processed_at
                ) VALUES (?, ?, NULL, ?, ?, 'READY', ?, NULL, ?, ?, ?, 1, ?, ?, ?, CURRENT_TIMESTAMP)
                """,
                documentId,
                projectId,
                "payment-runbook.md",
                "text/markdown",
                projectId + "/" + documentId + "/payment-runbook.md",
                128L,
                "1".repeat(64),
                adminId,
                TEST_EMBEDDING_MODEL,
                "v1",
                "knowledge-v2");
        jdbcTemplate.update(
                """
                INSERT INTO kb_document_chunk (
                    id, document_id, chunk_index, content, embedding, metadata_json
                ) VALUES (?, ?, 0, ?, ?::vector, ?::jsonb)
                """,
                UUID.randomUUID(),
                documentId,
                "当支付服务连接池耗尽时，先检查活跃连接数、慢 SQL 和连接泄漏。",
                vectorLiteral(embedding),
                "{\"projectId\":\"" + projectId + "\",\"documentId\":\"" + documentId + "\"}");

        String adminToken = loginAndGetToken(ADMIN_USERNAME, ADMIN_PASSWORD);
        mockMvc.perform(post("/api/v1/projects/{projectId}/knowledge/search", projectId)
                        .header("Authorization", bearer(adminToken))
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new KnowledgeSearchRequest(query, null, 3, 0.70D))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hits.length()").value(1))
                .andExpect(jsonPath("$.data.hits[0].documentName").value("payment-runbook.md"))
                .andExpect(jsonPath("$.data.hits[0].citation").value("payment-runbook.md（第1段）"))
                .andExpect(jsonPath("$.data.hits[0].retrievalSources").isArray())
                .andExpect(jsonPath("$.data.hits[0].indexVersion").value("knowledge-v2"));
    }

    /**
     * 验证语义相似度未达到高阈值时，错误码和配置键仍能通过关键词通道进入混合结果。
     *
     * @throws Exception 数据库写入、登录或 HTTP 断言失败时抛出
     */
    @Test
    void shouldReturnExactTechnicalTermThroughKeywordChannel() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID adminId = jdbcTemplate.queryForObject(
                "SELECT id FROM sys_user WHERE username = ?",
                UUID.class,
                ADMIN_USERNAME);
        float[] unrelatedEmbedding = new float[1536];
        unrelatedEmbedding[1535] = 1F;
        jdbcTemplate.update(
                "INSERT INTO project (id, name, status) VALUES (?, ?, 'ACTIVE')",
                projectId,
                "关键词混合检索项目-" + projectId);
        jdbcTemplate.update(
                """
                INSERT INTO kb_document (
                    id, project_id, service_id, name, content_type, status, storage_key,
                    failure_reason, file_size, checksum_sha256, created_by, chunk_count,
                    embedding_model, embedding_version, index_version, processed_at
                ) VALUES (?, ?, NULL, ?, 'text/markdown', 'READY', ?, NULL, 128, ?, ?, 1,
                          ?, ?, ?, CURRENT_TIMESTAMP)
                """,
                documentId,
                projectId,
                "database-errors.md",
                projectId + "/" + documentId + "/database-errors.md",
                "2".repeat(64),
                adminId,
                TEST_EMBEDDING_MODEL,
                "v1",
                "knowledge-v2");
        jdbcTemplate.update(
                """
                INSERT INTO kb_document_chunk (
                    id, document_id, chunk_index, content, embedding, metadata_json
                ) VALUES (?, ?, 0, ?, ?::vector, '{}'::jsonb)
                """,
                UUID.randomUUID(),
                documentId,
                "数据库连接失败时若出现 SQLSTATE-08001，应检查 JDBC_URL 和网络策略。",
                vectorLiteral(unrelatedEmbedding));

        UUID misleadingDocumentId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO kb_document (
                    id, project_id, service_id, name, content_type, status, storage_key,
                    failure_reason, file_size, checksum_sha256, created_by, chunk_count,
                    embedding_model, embedding_version, index_version, processed_at
                ) VALUES (?, ?, NULL, ?, 'text/markdown', 'READY', ?, NULL, 128, ?, ?, 1,
                          ?, ?, ?, CURRENT_TIMESTAMP)
                """,
                misleadingDocumentId,
                projectId,
                "similar-looking-config.md",
                projectId + "/" + misleadingDocumentId + "/similar-looking-config.md",
                "3".repeat(64),
                adminId,
                TEST_EMBEDDING_MODEL,
                "v1",
                "knowledge-v2");
        jdbcTemplate.update(
                """
                INSERT INTO kb_document_chunk (
                    id, document_id, chunk_index, content, embedding, metadata_json
                ) VALUES (?, ?, 0, ?, ?::vector, '{}'::jsonb)
                """,
                UUID.randomUUID(),
                misleadingDocumentId,
                "错误样例使用 JDBCXURL 作为伪配置名称。",
                vectorLiteral(unrelatedEmbedding));

        String adminToken = loginAndGetToken(ADMIN_USERNAME, ADMIN_PASSWORD);
        mockMvc.perform(post("/api/v1/projects/{projectId}/knowledge/search", projectId)
                        .header("Authorization", bearer(adminToken))
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new KnowledgeSearchRequest("SQLSTATE-08001 JDBC_URL", null, 3, 0.99D))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.retrievalMode").value("hybrid"))
                .andExpect(jsonPath("$.data.keywordCandidateCount").value(1))
                .andExpect(jsonPath("$.data.hits[0].documentName").value("database-errors.md"))
                .andExpect(jsonPath("$.data.hits[0].retrievalSources")
                        .value(org.hamcrest.Matchers.hasItem("KEYWORD")))
                .andExpect(jsonPath("$.data.hits[0].keywordScore").value(org.hamcrest.Matchers.greaterThan(0.0)));
    }

    /**
     * 将浮点数组序列化为 pgvector 接受的向量字面量。
     *
     * @param vector 检索测试向量
     * @return pgvector 向量文本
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
     * 使用管理员接口创建知识库测试开发者。
     *
     * @param adminToken 管理员 JWT
     * @return 新用户唯一标识
     * @throws Exception HTTP 调用或 JSON 解析失败时抛出
     */
    private UUID createDeveloper(String adminToken) throws Exception {
        String responseBody = mockMvc.perform(post("/api/v1/admin/users")
                        .header("Authorization", bearer(adminToken))
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateUserRequest(
                                DEVELOPER_USERNAME,
                                DEVELOPER_PASSWORD,
                                false))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return UUID.fromString(objectMapper.readTree(responseBody).path("data").path("id").asText());
    }

    /**
     * 将测试开发者加入目标项目并授予开发者角色。
     *
     * @param adminToken 管理员 JWT
     * @param projectId 项目唯一标识
     * @param developerId 开发者唯一标识
     * @throws Exception HTTP 调用失败时抛出
     */
    private void assignDeveloperRole(String adminToken, UUID projectId, UUID developerId) throws Exception {
        mockMvc.perform(put(
                                "/api/v1/projects/{projectId}/members/{userId}",
                                projectId,
                                developerId)
                        .header("Authorization", bearer(adminToken))
                        .contentType(APPLICATION_JSON)
                        .content("{\"roleCode\":\"DEVELOPER\"}"))
                .andExpect(status().isOk());
    }

    /**
     * 调用登录接口并提取 JWT。
     *
     * @param username 用户名
     * @param password 密码
     * @return JWT 文本
     * @throws Exception HTTP 调用或 JSON 解析失败时抛出
     */
    private String loginAndGetToken(String username, String password) throws Exception {
        String responseBody = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, password))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        JsonNode response = objectMapper.readTree(responseBody);
        return response.path("data").path("accessToken").asText();
    }

    /**
     * 轮询数据库直到异步导入完成或超时。
     *
     * @param documentId 文档唯一标识
     * @param timeout 最大等待时长
     * @throws InterruptedException 当前测试线程被中断时抛出
     */
    private void waitUntilReady(UUID documentId, Duration timeout) throws InterruptedException {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            String status = jdbcTemplate.queryForObject(
                    "SELECT status FROM kb_document WHERE id = ?",
                    String.class,
                    documentId);
            if ("READY".equals(status)) {
                return;
            }
            if ("FAILED".equals(status)) {
                String reason = jdbcTemplate.queryForObject(
                        "SELECT failure_reason FROM kb_document WHERE id = ?",
                        String.class,
                        documentId);
                throw new AssertionError("知识文档异步导入失败：" + reason);
            }
            Thread.sleep(100);
        }
        throw new AssertionError("等待知识文档异步导入完成超时");
    }

    /**
     * 构造 Bearer 认证请求头。
     *
     * @param token JWT 文本
     * @return Authorization 请求头值
     */
    private String bearer(String token) {
        return "Bearer " + token;
    }
}
