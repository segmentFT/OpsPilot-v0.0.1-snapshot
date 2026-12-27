package com.example.opspilot.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 认证授权模块的外部配置。
 *
 * <p>JWT 密钥和首次管理员密码都可以通过环境变量覆盖。生产环境必须使用独立随机密钥，
 * 首次管理员创建完成后应关闭引导开关并从运行环境中移除明文密码。</p>
 *
 * @param jwt JWT 签发与校验配置
 * @param bootstrapAdmin 首次管理员引导配置
 */
@ConfigurationProperties(prefix = "opspilot.security")
public record SecurityProperties(Jwt jwt, BootstrapAdmin bootstrapAdmin) {

    /**
     * JWT 签发参数。
     *
     * @param issuer 令牌签发者，用于阻止其他系统签发的令牌被误接受
     * @param secret HMAC 对称密钥，UTF-8 编码后不得少于 32 字节
     * @param accessTokenValidity 访问令牌有效期
     */
    public record Jwt(String issuer, String secret, Duration accessTokenValidity) {
    }

    /**
     * 空数据库首次管理员引导参数。
     *
     * @param enabled 是否允许在空数据库中创建首次管理员
     * @param username 首次管理员用户名
     * @param password 首次管理员明文密码，仅在启动时用于生成 BCrypt 哈希
     */
    public record BootstrapAdmin(boolean enabled, String username, String password) {
    }
}
