package com.example.opspilot.auth.service;

import com.example.opspilot.auth.config.SecurityProperties;
import com.example.opspilot.auth.domain.UserAccount;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 负责签发 OpsPilot 访问令牌。
 *
 * <p>令牌只携带用户标识、用户名和系统角色，不携带项目角色或密码信息。
 * 项目权限由数据库实时计算，避免把经常变化的成员关系固化在 JWT 中。</p>
 */
@Service
public class JwtTokenService {

    private final JwtEncoder jwtEncoder;
    private final SecurityProperties securityProperties;
    private final Clock clock;

    /**
     * 创建访问令牌服务，生产运行时使用系统 UTC 时钟。
     *
     * @param jwtEncoder JWT 编码器
     * @param securityProperties 外部安全配置
     */
    @Autowired
    public JwtTokenService(JwtEncoder jwtEncoder, SecurityProperties securityProperties) {
        this(jwtEncoder, securityProperties, Clock.systemUTC());
    }

    /**
     * 创建可注入时钟的访问令牌服务，便于测试令牌时间边界。
     *
     * @param jwtEncoder JWT 编码器
     * @param securityProperties 外部安全配置
     * @param clock 生成签发和过期时间使用的时钟
     */
    JwtTokenService(JwtEncoder jwtEncoder, SecurityProperties securityProperties, Clock clock) {
        this.jwtEncoder = jwtEncoder;
        this.securityProperties = securityProperties;
        this.clock = clock;
    }

    /**
     * 为已通过密码校验的用户签发短时访问令牌。
     *
     * @param account 已认证用户账号
     * @return 包含令牌文本和过期时间的结果
     */
    public IssuedToken issueAccessToken(UserAccount account) {
        Instant issuedAt = clock.instant();
        Instant expiresAt = issuedAt.plus(securityProperties.jwt().accessTokenValidity());
        List<String> roles = account.systemRoles().stream()
                .map(Enum::name)
                .sorted()
                .toList();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .id(UUID.randomUUID().toString())
                .issuer(securityProperties.jwt().issuer())
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .subject(account.id().toString())
                .claim("username", account.username())
                .claim("roles", roles)
                .build();
        JwsHeader headers = JwsHeader.with(MacAlgorithm.HS256)
                .type("JWT")
                .build();
        String tokenValue = jwtEncoder.encode(JwtEncoderParameters.from(headers, claims)).getTokenValue();
        return new IssuedToken(tokenValue, expiresAt);
    }

    /**
     * 已签发访问令牌的安全返回对象。
     *
     * @param value Bearer 令牌文本
     * @param expiresAt 令牌失效时间
     */
    public record IssuedToken(String value, Instant expiresAt) {
    }
}
