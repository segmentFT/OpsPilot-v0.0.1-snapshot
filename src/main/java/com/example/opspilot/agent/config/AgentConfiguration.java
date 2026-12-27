package com.example.opspilot.agent.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Agent 模块的 Spring 配置入口。
 *
 * <p>当前只负责启用类型安全的配置绑定。模型 HTTP 客户端由应用服务按配置创建，
 * 避免在本地模式下初始化任何外部连接。</p>
 */
@Configuration
@EnableConfigurationProperties(AgentProperties.class)
public class AgentConfiguration {
}
