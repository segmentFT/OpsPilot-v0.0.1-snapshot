package com.example.opspilot.auth.domain;

import java.util.Set;
import java.util.UUID;

/**
 * 认证模块使用的用户账号快照。
 *
 * <p>该对象包含密码哈希，仅允许在认证服务与用户仓储内部流转，不能直接作为接口响应返回。
 * 对外展示用户信息时必须转换为不含密码字段的响应对象。</p>
 *
 * @param id 用户唯一标识
 * @param username 登录用户名
 * @param passwordHash 使用 BCrypt 计算的密码哈希
 * @param status 账号状态
 * @param systemRoles 用户拥有的系统级角色，目前只允许管理员角色
 */
public record UserAccount(
        UUID id,
        String username,
        String passwordHash,
        UserStatus status,
        Set<RoleCode> systemRoles) {
}
