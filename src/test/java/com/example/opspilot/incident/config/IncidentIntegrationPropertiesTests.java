package com.example.opspilot.incident.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 故障工单集成配置的安全边界测试。
 */
class IncidentIntegrationPropertiesTests {

    /**
     * 验证默认配置使用本地模式，不要求外部令牌或项目映射。
     */
    @Test
    void usesLocalModeByDefault() {
        IncidentIntegrationProperties properties = new IncidentIntegrationProperties(null, null, null);

        assertThat(properties.mode()).isEqualTo("local");
        assertThat(properties.gitlab().projectMappings()).isEmpty();
        assertThat(properties.mcp().projectMappings()).isEmpty();
    }

    /**
     * 验证 GitLab 模式必须同时提供令牌和至少一条项目白名单映射。
     */
    @Test
    void requiresTokenAndProjectMappingForGitLabMode() {
        IncidentIntegrationProperties.GitLab gitlab = new IncidentIntegrationProperties.GitLab(
                "https://gitlab.example.com/api/v4",
                "",
                Duration.ofSeconds(5),
                true,
                "incident",
                "high",
                List.of("opspilot"),
                List.of());

        assertThatThrownBy(() -> new IncidentIntegrationProperties("gitlab", gitlab, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("访问令牌");
    }

    /**
     * 验证同一 OpsPilot 项目不能映射到多个外部项目，避免执行目标不确定。
     */
    @Test
    void rejectsDuplicateProjectMappings() {
        UUID projectId = UUID.randomUUID();

        assertThatThrownBy(() -> new IncidentIntegrationProperties.GitLab(
                "https://gitlab.example.com/api/v4",
                "token",
                Duration.ofSeconds(5),
                true,
                "incident",
                "critical",
                List.of("opspilot"),
                List.of(
                        new IncidentIntegrationProperties.ProjectMapping(projectId, "group/a"),
                        new IncidentIntegrationProperties.ProjectMapping(projectId, "group/b"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("重复项目");
    }

    /**
     * 验证 MCP 模式必须配置项目映射，且查询和创建工具不能使用同一名称。
     */
    @Test
    void validatesMcpProjectMappingAndDistinctTools() {
        IncidentIntegrationProperties.Mcp noMappings = new IncidentIntegrationProperties.Mcp(
                "http://localhost:8090",
                "/sse",
                "",
                Duration.ofSeconds(5),
                "incident-mcp-server",
                "incident_find_by_source",
                "incident_create",
                32_768,
                List.of());

        assertThatThrownBy(() -> new IncidentIntegrationProperties("mcp", null, noMappings))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("项目映射");

        assertThatThrownBy(() -> new IncidentIntegrationProperties.Mcp(
                "http://localhost:8090",
                "/sse",
                "",
                Duration.ofSeconds(5),
                "incident-mcp-server",
                "incident_tool",
                "incident_tool",
                32_768,
                List.of(new IncidentIntegrationProperties.ProjectMapping(
                        UUID.randomUUID(), "payment"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能使用同一名称");
    }
}
