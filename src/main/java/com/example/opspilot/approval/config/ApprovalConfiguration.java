package com.example.opspilot.approval.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 审批模块的 Spring Boot 配置入口。
 *
 * <p>当前配置启用类型安全的审批属性绑定；审批服务、仓储、Redis 锁和工具执行器继续由组件扫描加载。</p>
 */
@Configuration
@EnableConfigurationProperties(ApprovalProperties.class)
public class ApprovalConfiguration {
}
