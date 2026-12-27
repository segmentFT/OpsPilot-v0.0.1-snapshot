package com.example.opspilot;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 应用上下文冒烟测试。
 *
 * <p>该测试确认 Spring Boot 启动类、基础自动配置和全局组件能够被正确发现。
 * 具体数据库集成测试将在后续阶段使用 Testcontainers 增加。</p>
 */
class OpsPilotApplicationTests {

    /**
     * 验证应用上下文可以成功加载并在测试结束后正常关闭。
     *
     * <p>测试以非 Web 模式启动完整 Spring Boot 自动配置，并使用 H2 替代本地 PostgreSQL。
     * 直接关闭应用上下文可以避免后台资源残留，同时不要求测试环境启动 Docker 服务。</p>
     */
    @Test
    void applicationContextLoads() {
        SpringApplication application = new SpringApplication(OpsPilotApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);

        try (var context = application.run(
                "--spring.profiles.active=test",
                "--spring.datasource.url=jdbc:h2:mem:opspilot;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "--spring.datasource.username=sa",
                "--spring.datasource.password=",
                "--spring.datasource.driver-class-name=org.h2.Driver",
                "--spring.flyway.enabled=false",
                "--spring.data.redis.repositories.enabled=false",
                "--management.health.redis.enabled=false")) {
            assertThat(context.isActive()).isTrue();
        }
    }
}
