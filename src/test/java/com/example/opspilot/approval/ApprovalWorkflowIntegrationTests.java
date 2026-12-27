package com.example.opspilot.approval;

import com.example.opspilot.OpsPilotApplication;
import com.example.opspilot.auth.web.CreateUserRequest;
import com.example.opspilot.auth.web.LoginRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 审批、Redis 执行锁和故障工单幂等写入的端到端集成测试。
 *
 * <p>测试使用真实 PostgreSQL 与 Redis 容器，覆盖开发者申请、管理员批准、开发者执行、
 * 重复执行返回原结果，以及同一幂等键不能绑定不同参数的完整流程。</p>
 */
@Testcontainers
@SpringBootTest(classes = OpsPilotApplication.class)
@AutoConfigureMockMvc
class ApprovalWorkflowIntegrationTests {

    private static final String ADMIN_USERNAME = "approval-admin";
    private static final String ADMIN_PASSWORD = "approval-admin-password-2026";
    private static final String DEVELOPER_USERNAME = "approval-developer";
    private static final String DEVELOPER_PASSWORD = "approval-developer-password-2026";

    /** 使用真实 pgvector PostgreSQL 17 验证审批迁移、条件更新和下游唯一约束。 */
    @Container
    private static final PostgreSQLContainer<?> POSTGRESQL = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg17")
                    .asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("opspilot")
            .withUsername("opspilot")
            .withPassword("opspilot_approval_test_password");

    /** 使用真实 Redis 验证跨节点执行锁使用的 SET NX 和令牌释放脚本。 */
    @Container
    private static final GenericContainer<?> REDIS = new GenericContainer<>(
            DockerImageName.parse("redis:7.4-alpine"))
            .withExposedPorts(6379);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * 将容器地址和测试专用安全配置注入应用上下文。
     *
     * @param registry Spring 测试动态属性注册器
     */
    @DynamicPropertySource
    static void registerApplicationProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRESQL::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRESQL::getUsername);
        registry.add("spring.datasource.password", POSTGRESQL::getPassword);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("management.health.redis.enabled", () -> "false");
        registry.add("opspilot.approval.lock-mode", () -> "redis");
        registry.add("opspilot.security.jwt.issuer", () -> "opspilot-approval-test");
        registry.add(
                "opspilot.security.jwt.secret",
                () -> "opspilot-approval-test-secret-with-more-than-32-bytes");
        registry.add("opspilot.security.bootstrap-admin.enabled", () -> "true");
        registry.add("opspilot.security.bootstrap-admin.username", () -> ADMIN_USERNAME);
        registry.add("opspilot.security.bootstrap-admin.password", () -> ADMIN_PASSWORD);
    }

    /**
     * 验证获批工单工具从申请到执行的完整链路，并确认重复调用只创建一张工单。
     *
     * @throws Exception HTTP 请求或 JSON 解析失败时抛出
     */
    @Test
    void shouldApproveAndExecuteIncidentExactlyOnce() throws Exception {
        UUID projectId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO project (id, name, status) VALUES (?, ?, 'ACTIVE')",
                projectId,
                "审批集成测试项目");

        String adminToken = loginAndGetToken(ADMIN_USERNAME, ADMIN_PASSWORD);
        UUID developerId = createDeveloper(adminToken);
        assignDeveloper(projectId, developerId, adminToken);
        String developerToken = loginAndGetToken(DEVELOPER_USERNAME, DEVELOPER_PASSWORD);

        String idempotencyKey = "incident-" + UUID.randomUUID();
        Map<String, Object> requestBody = approvalRequest(
                idempotencyKey,
                "支付服务出现持续 502",
                "支付服务错误率超过告警阈值，需要创建故障工单跟踪处置");
        String createdBody = mockMvc.perform(post("/api/v1/projects/{projectId}/approvals", projectId)
                        .header("Authorization", bearer(developerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requestBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.toolName").value("incident.create"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID approvalId = UUID.fromString(
                objectMapper.readTree(createdBody).path("data").path("id").asText());

        mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/approvals/{taskId}/execute",
                        projectId,
                        approvalId)
                        .header("Authorization", bearer(developerToken)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("APPROVAL_STATE_CONFLICT"));

        mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/approvals/{taskId}/approve",
                        projectId,
                        approvalId)
                        .header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"故障影响明确，同意创建工单\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        String firstExecution = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/approvals/{taskId}/execute",
                        projectId,
                        approvalId)
                        .header("Authorization", bearer(developerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("EXECUTED"))
                .andExpect(jsonPath("$.data.executionResult.status").value("OPEN"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String firstIncidentId = objectMapper.readTree(firstExecution)
                .path("data")
                .path("executionResult")
                .path("incidentId")
                .asText();

        String repeatedExecution = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/approvals/{taskId}/execute",
                        projectId,
                        approvalId)
                        .header("Authorization", bearer(developerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("EXECUTED"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(objectMapper.readTree(repeatedExecution)
                .path("data")
                .path("executionResult")
                .path("incidentId")
                .asText()).isEqualTo(firstIncidentId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM incident_ticket WHERE source_approval_task_id = ?",
                Integer.class,
                approvalId)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT delivery_status FROM incident_ticket WHERE source_approval_task_id = ?",
                String.class,
                approvalId)).isEqualTo("DELIVERED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT external_system FROM incident_ticket WHERE source_approval_task_id = ?",
                String.class,
                approvalId)).isEqualTo("local");

        String replayBody = mockMvc.perform(post("/api/v1/projects/{projectId}/approvals", projectId)
                        .header("Authorization", bearer(developerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(requestBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(approvalId.toString()))
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(objectMapper.readTree(replayBody).path("data").path("status").asText())
                .isEqualTo("EXECUTED");

        Map<String, Object> changedRequest = approvalRequest(
                idempotencyKey,
                "支付服务出现持续 503",
                "尝试用相同幂等键替换已经审批的参数");
        mockMvc.perform(post("/api/v1/projects/{projectId}/approvals", projectId)
                        .header("Authorization", bearer(developerToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(changedRequest)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("APPROVAL_IDEMPOTENCY_CONFLICT"));

        String selfApprovalBody = mockMvc.perform(post("/api/v1/projects/{projectId}/approvals", projectId)
                        .header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(approvalRequest(
                                "self-approval-" + UUID.randomUUID(),
                                "管理员自助审批测试",
                                "验证默认四眼原则阻止申请人批准自己的操作"))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID selfApprovalId = UUID.fromString(
                objectMapper.readTree(selfApprovalBody).path("data").path("id").asText());
        mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/approvals/{taskId}/approve",
                        projectId,
                        selfApprovalId)
                        .header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"尝试自我审批\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("APPROVAL_SELF_DECISION_FORBIDDEN"));
    }

    /**
     * 创建端到端测试使用的开发者账号。
     *
     * @param adminToken 系统管理员访问令牌
     * @return 新建开发者唯一标识
     * @throws Exception HTTP 请求或 JSON 解析失败时抛出
     */
    private UUID createDeveloper(String adminToken) throws Exception {
        String response = mockMvc.perform(post("/api/v1/admin/users")
                        .header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateUserRequest(
                                DEVELOPER_USERNAME,
                                DEVELOPER_PASSWORD,
                                false))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return UUID.fromString(objectMapper.readTree(response).path("data").path("id").asText());
    }

    /**
     * 将开发者角色分配给测试项目。
     *
     * @param projectId 项目标识
     * @param developerId 开发者标识
     * @param adminToken 系统管理员访问令牌
     * @throws Exception HTTP 请求失败时抛出
     */
    private void assignDeveloper(UUID projectId, UUID developerId, String adminToken) throws Exception {
        mockMvc.perform(put("/api/v1/projects/{projectId}/members/{userId}", projectId, developerId)
                        .header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCode\":\"DEVELOPER\"}"))
                .andExpect(status().isOk());
    }

    /**
     * 构造创建故障工单的审批请求体。
     *
     * @param idempotencyKey 业务幂等键
     * @param title 工单标题
     * @param summary 工单摘要
     * @return 可以直接序列化的请求对象
     */
    private Map<String, Object> approvalRequest(String idempotencyKey, String title, String summary) {
        return Map.of(
                "toolName", "incident.create",
                "arguments", Map.of(
                        "title", title,
                        "summary", summary,
                        "service", "payment-service"),
                "requestSummary", "创建支付服务故障工单，供值班人员持续跟踪",
                "idempotencyKey", idempotencyKey);
    }

    /**
     * 调用登录接口并提取访问令牌。
     *
     * @param username 登录用户名
     * @param password 登录密码
     * @return JWT 访问令牌
     * @throws Exception HTTP 请求或 JSON 解析失败时抛出
     */
    private String loginAndGetToken(String username, String password) throws Exception {
        String responseBody = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, password))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        JsonNode response = objectMapper.readTree(responseBody);
        return response.path("data").path("accessToken").asText();
    }

    /**
     * 构造 Bearer 认证请求头。
     *
     * @param token JWT 访问令牌
     * @return Authorization 请求头值
     */
    private String bearer(String token) {
        return "Bearer " + token;
    }
}
