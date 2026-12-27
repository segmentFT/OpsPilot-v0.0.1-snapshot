package com.example.opspilot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * OpsPilot 应用启动类。
 *
 * <p>该类负责启动 Spring Boot 容器，并通过组件扫描加载项目各模块的配置、控制器、服务和基础设施组件。
 * 业务逻辑不应直接写入启动方法，以便后续测试和部署环境复用应用上下文。</p>
 */
@SpringBootApplication
public class OpsPilotApplication {

    /**
     * 启动 OpsPilot 服务。
     *
     * @param args 启动参数，例如 Spring Boot 配置覆盖参数
     */
    public static void main(String[] args) {
        SpringApplication.run(OpsPilotApplication.class, args);
    }
}
