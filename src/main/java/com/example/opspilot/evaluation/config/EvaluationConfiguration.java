package com.example.opspilot.evaluation.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 评测模块的 Spring 配置入口。
 *
 * <p>评测服务不创建新的数据库或模型客户端，只绑定评测集位置和令牌价格配置。</p>
 */
@Configuration
@EnableConfigurationProperties(EvaluationProperties.class)
public class EvaluationConfiguration {
}
