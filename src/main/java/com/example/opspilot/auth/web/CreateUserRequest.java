package com.example.opspilot.auth.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 系统管理员创建用户的请求。
 *
 * @param username 登录用户名，只允许字母、数字、点、下划线和连字符
 * @param password 初始密码，至少 8 个字符且最多 128 个字符
 * @param systemAdministrator 是否同时授予跨项目系统管理员角色
 */
public record CreateUserRequest(
        @NotBlank(message = "用户名不能为空")
        @Size(min = 3, max = 64, message = "用户名长度必须为 3 到 64 个字符")
        @Pattern(regexp = "[A-Za-z0-9._-]+", message = "用户名只能包含字母、数字、点、下划线和连字符")
        String username,
        @NotBlank(message = "密码不能为空")
        @Size(min = 8, max = 128, message = "密码长度必须为 8 到 128 个字符")
        String password,
        boolean systemAdministrator) {
}
