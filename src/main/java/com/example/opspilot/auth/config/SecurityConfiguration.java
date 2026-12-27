package com.example.opspilot.auth.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.example.opspilot.auth.service.OpsPilotUserDetailsService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * OpsPilot 的 Spring Security 配置。
 *
 * <p>系统采用无状态 Bearer JWT，不创建服务器会话。登录接口、基础探针和健康检查允许匿名访问，
 * 其余业务接口必须携带有效令牌；更细粒度的项目权限由方法级授权服务判断。</p>
 */
@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfiguration {

    private static final int MINIMUM_SECRET_BYTES = 32;

    /**
     * 构建 HTTP 安全过滤链。
     *
     * @param http Spring Security HTTP 配置入口
     * @param authenticationEntryPoint 未认证请求处理器
     * @param accessDeniedHandler 权限不足处理器
     * @param jwtAuthenticationConverter JWT 角色转换器
     * @return 应用使用的安全过滤链
     * @throws Exception Spring Security 组装过滤链失败时抛出
     */
    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            RestAuthenticationEntryPoint authenticationEntryPoint,
            RestAccessDeniedHandler accessDeniedHandler,
            Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(
                                "/api/v1/auth/login",
                                "/api/v1/system/**",
                                "/actuator/health/**",
                                "/actuator/info",
                                // Prometheus 需要无状态抓取指标；生产环境应在网络层限制该端点的来源。
                                "/actuator/prometheus")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler));
        return http.build();
    }

    /**
     * 创建 BCrypt 密码编码器。
     *
     * <p>BCrypt 每次编码都会生成随机盐，数据库中只保存哈希结果，不保存或记录明文密码。</p>
     *
     * @return 密码编码器
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * 创建基于数据库用户详情服务的认证管理器。
     *
     * @param userDetailsService OpsPilot 用户详情服务
     * @param passwordEncoder BCrypt 密码编码器
     * @return 用户名密码认证管理器
     */
    @Bean
    public AuthenticationManager authenticationManager(
            OpsPilotUserDetailsService userDetailsService,
            PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    /**
     * 创建使用 HMAC SHA-256 的 JWT 编码器。
     *
     * @param properties 外部安全配置
     * @return JWT 编码器
     */
    @Bean
    public JwtEncoder jwtEncoder(SecurityProperties properties) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(secretKey(properties)));
    }

    /**
     * 创建 JWT 解码器，并同时校验签名、过期时间、可用时间和签发者。
     *
     * @param properties 外部安全配置
     * @return JWT 解码器
     */
    @Bean
    public JwtDecoder jwtDecoder(SecurityProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey(properties))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(properties.jwt().issuer()));
        return decoder;
    }

    /**
     * 将 JWT 中的系统角色转换为 Spring Security 角色权限。
     *
     * <p>项目角色不会写入令牌，而是在每次项目授权时实时读取数据库，避免成员权限变更后继续沿用旧令牌权限。</p>
     *
     * @return JWT 认证对象转换器
     */
    @Bean
    public Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authoritiesConverter = new JwtGrantedAuthoritiesConverter();
        authoritiesConverter.setAuthoritiesClaimName("roles");
        authoritiesConverter.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter authenticationConverter = new JwtAuthenticationConverter();
        authenticationConverter.setJwtGrantedAuthoritiesConverter(authoritiesConverter);
        authenticationConverter.setPrincipalClaimName("sub");
        return authenticationConverter;
    }

    /**
     * 从配置中构造 HMAC 密钥，并拒绝长度不足的弱密钥。
     *
     * @param properties 外部安全配置
     * @return HMAC SHA-256 密钥
     * @throws IllegalStateException 密钥为空或少于 32 字节时抛出
     */
    private SecretKey secretKey(SecurityProperties properties) {
        String configuredSecret = properties.jwt().secret();
        byte[] secretBytes = configuredSecret == null
                ? new byte[0]
                : configuredSecret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < MINIMUM_SECRET_BYTES) {
            throw new IllegalStateException("JWT 密钥不得少于 32 字节");
        }
        return new SecretKeySpec(secretBytes, "HmacSHA256");
    }
}
