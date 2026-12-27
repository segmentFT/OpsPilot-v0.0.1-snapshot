package com.example.opspilot.auth.web;

import com.example.opspilot.auth.domain.RoleCode;
import com.example.opspilot.auth.domain.UserStatus;

import java.util.Set;
import java.util.UUID;

/**
 * 当前登录用户的公开信息。
 *
 * @param id 用户唯一标识
 * @param username 登录用户名
 * @param status 当前账号状态
 * @param systemRoles 系统级角色集合
 */
public record CurrentUserResponse(
        UUID id,
        String username,
        UserStatus status,
        Set<RoleCode> systemRoles) {
}
