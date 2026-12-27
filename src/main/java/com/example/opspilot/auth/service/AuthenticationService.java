package com.example.opspilot.auth.service;

import com.example.opspilot.auth.domain.UserAccount;
import com.example.opspilot.auth.repository.UserAccountRepository;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;

/**
 * 处理用户名密码登录和访问令牌签发。
 *
 * <p>无论用户名不存在、密码错误还是账号被禁用，接口都返回相同的认证失败信息，
 * 防止攻击者通过响应差异推断系统中的有效账号。</p>
 */
@Service
public class AuthenticationService {

    private final AuthenticationManager authenticationManager;
    private final UserAccountRepository userAccountRepository;
    private final JwtTokenService jwtTokenService;

    /**
     * 创建登录认证服务。
     *
     * @param authenticationManager Spring Security 认证管理器
     * @param userAccountRepository 用户账号仓储
     * @param jwtTokenService JWT 签发服务
     */
    public AuthenticationService(
            AuthenticationManager authenticationManager,
            UserAccountRepository userAccountRepository,
            JwtTokenService jwtTokenService) {
        this.authenticationManager = authenticationManager;
        this.userAccountRepository = userAccountRepository;
        this.jwtTokenService = jwtTokenService;
    }

    /**
     * 校验用户名密码并签发短时访问令牌。
     *
     * @param username 登录用户名
     * @param password 登录明文密码，仅在本次认证调用中使用
     * @return 登录成功结果
     * @throws BusinessException 凭据错误、账号禁用或账号状态异常时抛出
     */
    public LoginResult login(String username, String password) {
        String normalizedUsername = username.trim();
        try {
            authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(normalizedUsername, password));
        } catch (AuthenticationException exception) {
            throw new BusinessException(ErrorCode.AUTHENTICATION_FAILED);
        }

        UserAccount account = userAccountRepository.findByUsername(normalizedUsername)
                .orElseThrow(() -> new BusinessException(ErrorCode.AUTHENTICATION_FAILED));
        JwtTokenService.IssuedToken token = jwtTokenService.issueAccessToken(account);
        return new LoginResult(account, token);
    }

    /**
     * 登录成功后的内部结果。
     *
     * @param account 已认证账号
     * @param token 已签发访问令牌
     */
    public record LoginResult(UserAccount account, JwtTokenService.IssuedToken token) {
    }
}
