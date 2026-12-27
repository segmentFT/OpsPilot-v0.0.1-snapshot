package com.example.opspilot.tool;

import com.example.opspilot.OpsPilotApplication;
import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.tool.domain.ToolDefinition;
import com.example.opspilot.tool.domain.ToolRiskLevel;
import com.example.opspilot.tool.service.ToolRegistryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 工具注册中心 PostgreSQL 集成测试。
 *
 * <p>该测试执行真实 Flyway 迁移和 JDBC 仓储，确认 JSONB Schema、默认工具种子数据、幂等更新
 * 以及调用参数校验在真实数据库环境下可以协同工作。</p>
 */
@Testcontainers
@SpringBootTest(classes = OpsPilotApplication.class)
class ToolRegistryIntegrationTests {

    /** 使用 pgvector PostgreSQL 容器验证工具定义迁移与 JDBC 读写。 */
    @Container
    private static final PostgreSQLContainer<?> POSTGRESQL = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg17")
                    .asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("opspilot")
            .withUsername("opspilot")
            .withPassword("opspilot_tool_test_password");

    @Autowired
    private ToolRegistryService toolRegistryService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * 将容器数据库和测试专用安全配置注入 Spring Boot。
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
        registry.add("opspilot.security.jwt.issuer", () -> "opspilot-tool-test");
        registry.add(
                "opspilot.security.jwt.secret",
                () -> "opspilot-tool-test-secret-with-more-than-32-bytes");
    }

    /**
     * 验证迁移预置工具可以被读取，并且 JSON Schema 参数约束生效。
     */
    @Test
    void shouldReadSeededToolAndValidateArguments() {
        assertThat(toolRegistryService.listEnabled())
                .extracting(ToolDefinition::name)
                .contains("log.search", "metric.query", "incident.create");

        ToolDefinition definition = toolRegistryService.validateInvocation(
                "log.search",
                Map.of("service", "payment", "keyword", "502"));

        assertThat(definition.requiredPermission()).isEqualTo(PermissionCode.TOOL_READ_EXECUTE);
        assertThat(definition.inputSchema()).contains("additionalProperties");
    }

    /**
     * 验证重复注册会更新元数据但保留同一个工具唯一标识。
     */
    @Test
    void shouldUpsertToolDefinitionByStableName() {
        String name = "test.lookup";
        Instant now = Instant.now();
        ToolDefinition first = new ToolDefinition(
                UUID.randomUUID(),
                name,
                "第一次名称",
                "第一次描述",
                schema(),
                ToolOperationType.READ_ONLY,
                PermissionCode.TOOL_READ_EXECUTE,
                ToolRiskLevel.LOW,
                3000,
                true,
                now,
                now);
        ToolDefinition saved = toolRegistryService.register(first);

        ToolDefinition second = new ToolDefinition(
                UUID.randomUUID(),
                name,
                "更新后的名称",
                "更新后的描述",
                schema(),
                ToolOperationType.READ_ONLY,
                PermissionCode.TOOL_READ_EXECUTE,
                ToolRiskLevel.MEDIUM,
                5000,
                true,
                now,
                now);
        ToolDefinition updated = toolRegistryService.register(second);

        assertThat(updated.id()).isEqualTo(saved.id());
        assertThat(updated.displayName()).isEqualTo("更新后的名称");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tool_definition WHERE name = ?",
                Integer.class,
                name)).isEqualTo(1);
    }

    /**
     * 创建最小的对象参数 Schema。
     *
     * @return JSON Schema 文本
     */
    private String schema() {
        return """
                {
                  "type":"object",
                  "properties":{"keyword":{"type":"string","minLength":1,"maxLength":100}},
                  "required":["keyword"],
                  "additionalProperties":false
                }
                """;
    }
}
