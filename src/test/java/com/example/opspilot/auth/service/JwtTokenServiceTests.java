package com.example.opspilot.auth.service;

import com.example.opspilot.auth.config.SecurityConfiguration;
import com.example.opspilot.auth.config.SecurityProperties;
import com.example.opspilot.auth.domain.RoleCode;
import com.example.opspilot.auth.domain.UserAccount;
import com.example.opspilot.auth.domain.UserStatus;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JWT 访问令牌签发与校验测试。
 *
 * <p>测试使用与生产配置相同的 HMAC 编码器和解码器，能够发现签名算法头、密钥长度、签发者
 * 或核心声明配置不一致的问题。</p>
 */
class JwtTokenServiceTests {

    /**
     * 验证签发的 HS256 令牌可以被资源服务器配置解码，并包含用户和系统角色声明。
     */
    @Test
    void shouldIssueDecodableHs256Token() {
        SecurityProperties properties = new SecurityProperties(
                new SecurityProperties.Jwt(
                        "opspilot-test",
                        "opspilot-test-secret-with-at-least-32-bytes",
                        Duration.ofMinutes(30)),
                new SecurityProperties.BootstrapAdmin(false, "admin", ""));
        SecurityConfiguration configuration = new SecurityConfiguration();
        JwtTokenService tokenService = new JwtTokenService(
                configuration.jwtEncoder(properties),
                properties);
        UUID userId = UUID.randomUUID();
        UserAccount account = new UserAccount(
                userId,
                "admin",
                "encoded-password",
                UserStatus.ACTIVE,
                Set.of(RoleCode.ADMIN));

        JwtTokenService.IssuedToken issuedToken = tokenService.issueAccessToken(account);
        JwtDecoder decoder = configuration.jwtDecoder(properties);
        Jwt decodedToken = decoder.decode(issuedToken.value());

        assertThat(decodedToken.getSubject()).isEqualTo(userId.toString());
        assertThat(decodedToken.getClaimAsString("username")).isEqualTo("admin");
        assertThat(decodedToken.getClaimAsStringList("roles")).containsExactly("ADMIN");
        assertThat(decodedToken.getHeaders().get("alg")).isEqualTo("HS256");
        assertThat(decodedToken.getExpiresAt())
                .isEqualTo(issuedToken.expiresAt().truncatedTo(ChronoUnit.SECONDS));
    }
}
