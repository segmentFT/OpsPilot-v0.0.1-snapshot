package com.example.opspilot.auth.web;

import com.example.opspilot.OpsPilotApplication;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 认证与权限控制的 PostgreSQL 集成测试。
 *
 * <p>测试在真实 pgvector PostgreSQL 容器中执行当前全部 Flyway 迁移，并覆盖首次管理员创建、
 * 登录签发 JWT、管理员创建普通用户、项目角色分配以及普通用户携带 JWT 查询实时项目权限的完整链路。</p>
 */
@Testcontainers
@SpringBootTest(classes = OpsPilotApplication.class)
@AutoConfigureMockMvc
class AuthenticationAuthorizationIntegrationTests {

    private static final String ADMIN_USERNAME = "integration-admin";
    private static final String ADMIN_PASSWORD = "integration-password-2026";
    private static final String DEVELOPER_USERNAME = "integration-developer";
    private static final String DEVELOPER_PASSWORD = "developer-password-2026";

    /** 使用与本地开发环境一致的 pgvector PostgreSQL 17 镜像验证迁移兼容性。 */
    @Container
    private static final PostgreSQLContainer<?> POSTGRESQL = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg17")
                    .asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("opspilot")
            .withUsername("opspilot")
            .withPassword("opspilot_test_password");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * 将容器数据库和测试专用安全参数注入 Spring Boot 应用上下文。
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
        registry.add("opspilot.security.jwt.issuer", () -> "opspilot-integration-test");
        registry.add(
                "opspilot.security.jwt.secret",
                () -> "opspilot-integration-test-secret-with-more-than-32-bytes");
        registry.add("opspilot.security.bootstrap-admin.enabled", () -> "true");
        registry.add("opspilot.security.bootstrap-admin.username", () -> ADMIN_USERNAME);
        registry.add("opspilot.security.bootstrap-admin.password", () -> ADMIN_PASSWORD);
    }

    /**
     * 验证从管理员登录到开发者获得项目权限的完整业务流程。
     *
     * @throws Exception MockMvc 请求执行或 JSON 解析失败时抛出
     */
    @Test
    void shouldAuthenticateAndApplyProjectRoleImmediately() throws Exception {
        UUID projectId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO project (id, name, status) VALUES (?, ?, 'ACTIVE')",
                projectId,
                "集成测试项目");

        String adminToken = loginAndGetToken(ADMIN_USERNAME, ADMIN_PASSWORD);
        String createUserResponse = mockMvc.perform(post("/api/v1/admin/users")
                        .header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateUserRequest(
                                DEVELOPER_USERNAME,
                                DEVELOPER_PASSWORD,
                                false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.username").value(DEVELOPER_USERNAME))
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID developerId = UUID.fromString(
                objectMapper.readTree(createUserResponse).path("data").path("id").asText());

        mockMvc.perform(put("/api/v1/projects/{projectId}/members/{userId}", projectId, developerId)
                        .header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCode\":\"DEVELOPER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles[0]").value("DEVELOPER"))
                .andExpect(jsonPath("$.data.permissions").isArray());

        String developerToken = loginAndGetToken(DEVELOPER_USERNAME, DEVELOPER_PASSWORD);
        mockMvc.perform(get("/api/v1/projects/{projectId}/access/me", projectId)
                        .header("Authorization", bearer(developerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(developerId.toString()))
                .andExpect(jsonPath("$.data.roles[0]").value("DEVELOPER"))
                .andExpect(jsonPath("$.data.permissions").isArray())
                .andExpect(jsonPath("$.data.permissions.length()").value(4));
    }

    /**
     * 调用登录接口并从统一响应中提取访问令牌。
     *
     * @param username 登录用户名
     * @param password 登录密码
     * @return JWT 访问令牌文本
     * @throws Exception MockMvc 请求执行或 JSON 解析失败时抛出
     */
    private String loginAndGetToken(String username, String password) throws Exception {
        String responseBody = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, password))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        JsonNode response = objectMapper.readTree(responseBody);
        return response.path("data").path("accessToken").asText();
    }

    /**
     * 按 HTTP Bearer 认证规范拼接访问令牌请求头。
     *
     * @param token JWT 访问令牌
     * @return Authorization 请求头值
     */
    private String bearer(String token) {
        return "Bearer " + token;
    }
}
