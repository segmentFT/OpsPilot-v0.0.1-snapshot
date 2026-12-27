package com.example.opspilot.auth.service;

import com.example.opspilot.auth.domain.RoleCode;
import com.example.opspilot.auth.domain.UserAccount;
import com.example.opspilot.auth.domain.UserStatus;
import com.example.opspilot.auth.repository.UserAccountRepository;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 登录认证服务单元测试。
 *
 * <p>测试关注登录成功后的令牌签发，以及不同底层认证错误必须统一转换为安全业务错误。</p>
 */
class AuthenticationServiceTests {

    private AuthenticationManager authenticationManager;
    private UserAccountRepository userAccountRepository;
    private JwtTokenService jwtTokenService;
    private AuthenticationService authenticationService;

    /**
     * 在每个测试前创建隔离的认证服务和依赖替身。
     */
    @BeforeEach
    void setUp() {
        authenticationManager = mock(AuthenticationManager.class);
        userAccountRepository = mock(UserAccountRepository.class);
        jwtTokenService = mock(JwtTokenService.class);
        authenticationService = new AuthenticationService(
                authenticationManager,
                userAccountRepository,
                jwtTokenService);
    }

    /**
     * 验证正确凭据会返回用户账号和已签发令牌。
     */
    @Test
    void shouldIssueTokenAfterSuccessfulAuthentication() {
        UUID userId = UUID.randomUUID();
        UserAccount account = new UserAccount(
                userId,
                "admin",
                "encoded-password",
                UserStatus.ACTIVE,
                Set.of(RoleCode.ADMIN));
        JwtTokenService.IssuedToken token = new JwtTokenService.IssuedToken(
                "signed-token",
                Instant.parse("2026-11-10T00:00:00Z"));
        when(authenticationManager.authenticate(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(userAccountRepository.findByUsername("admin")).thenReturn(Optional.of(account));
        when(jwtTokenService.issueAccessToken(account)).thenReturn(token);

        AuthenticationService.LoginResult result = authenticationService.login(" admin ", "correct-password");

        assertThat(result.account()).isEqualTo(account);
        assertThat(result.token()).isEqualTo(token);
    }

    /**
     * 验证底层密码错误不会把具体认证异常暴露给调用方。
     */
    @Test
    void shouldHideAuthenticationFailureDetails() {
        when(authenticationManager.authenticate(any()))
                .thenThrow(new BadCredentialsException("底层密码校验失败"));

        assertThatThrownBy(() -> authenticationService.login("unknown", "wrong-password"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.AUTHENTICATION_FAILED));
    }
}
