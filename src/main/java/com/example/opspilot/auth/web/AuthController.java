package com.example.opspilot.auth.web;

import com.example.opspilot.auth.domain.UserAccount;
import com.example.opspilot.auth.service.AuthenticationService;
import com.example.opspilot.auth.service.ProjectAuthorizationService;
import com.example.opspilot.auth.service.UserAdministrationService;
import com.example.opspilot.common.web.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

/**
 * 提供登录和当前身份查询接口。
 *
 * <p>登录接口允许匿名访问，其余接口由安全过滤链要求有效 Bearer JWT。
 * 控制器只返回用户公开字段，不会暴露密码哈希或底层认证异常。</p>
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthenticationService authenticationService;
    private final ProjectAuthorizationService projectAuthorizationService;
    private final UserAdministrationService userAdministrationService;

    /**
     * 创建认证接口控制器。
     *
     * @param authenticationService 登录认证服务
     * @param projectAuthorizationService 当前身份解析服务
     * @param userAdministrationService 用户查询服务
     */
    public AuthController(
            AuthenticationService authenticationService,
            ProjectAuthorizationService projectAuthorizationService,
            UserAdministrationService userAdministrationService) {
        this.authenticationService = authenticationService;
        this.projectAuthorizationService = projectAuthorizationService;
        this.userAdministrationService = userAdministrationService;
    }

    /**
     * 校验用户名密码并返回短时 JWT。
     *
     * @param request 已通过基础字段校验的登录请求
     * @return 包含访问令牌和用户公开信息的统一响应
     */
    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthenticationService.LoginResult result = authenticationService.login(
                request.username(),
                request.password());
        UserAccount account = result.account();
        return ApiResponse.success(new LoginResponse(
                result.token().value(),
                "Bearer",
                result.token().expiresAt(),
                account.id(),
                account.username(),
                Set.copyOf(account.systemRoles())));
    }

    /**
     * 查询当前令牌对应的用户公开信息。
     *
     * @param authentication Spring Security 当前认证信息
     * @return 当前用户公开信息
     */
    @GetMapping("/me")
    public ApiResponse<CurrentUserResponse> me(Authentication authentication) {
        UserAccount account = userAdministrationService.getUser(
                projectAuthorizationService.currentUserId(authentication));
        return ApiResponse.success(new CurrentUserResponse(
                account.id(),
                account.username(),
                account.status(),
                Set.copyOf(account.systemRoles())));
    }
}
