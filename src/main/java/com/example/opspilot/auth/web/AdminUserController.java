package com.example.opspilot.auth.web;

import com.example.opspilot.auth.domain.UserAccount;
import com.example.opspilot.auth.service.UserAdministrationService;
import com.example.opspilot.common.web.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

/**
 * 系统管理员使用的用户管理接口。
 *
 * <p>控制器整体要求 JWT 中包含系统管理员角色。项目管理员不能调用该接口创建账号，
 * 只能在已有用户范围内管理自己负责项目的成员。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/users")
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {

    private final UserAdministrationService userAdministrationService;

    /**
     * 创建管理员用户接口。
     *
     * @param userAdministrationService 用户管理服务
     */
    public AdminUserController(UserAdministrationService userAdministrationService) {
        this.userAdministrationService = userAdministrationService;
    }

    /**
     * 创建普通用户或系统管理员。
     *
     * @param request 已通过字段约束校验的创建请求
     * @return 新用户公开信息
     */
    @PostMapping
    public ApiResponse<CurrentUserResponse> createUser(@Valid @RequestBody CreateUserRequest request) {
        UserAccount account = userAdministrationService.createUser(
                request.username(),
                request.password(),
                request.systemAdministrator());
        return ApiResponse.success(new CurrentUserResponse(
                account.id(),
                account.username(),
                account.status(),
                Set.copyOf(account.systemRoles())));
    }
}
