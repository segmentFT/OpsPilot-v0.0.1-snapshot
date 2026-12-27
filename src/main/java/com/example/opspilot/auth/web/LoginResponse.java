package com.example.opspilot.auth.web;

import com.example.opspilot.auth.domain.RoleCode;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * 登录成功响应。
 *
 * <p>客户端应在后续请求的 {@code Authorization} 请求头中使用 Bearer 方式携带访问令牌。
 * 响应不包含密码哈希，也不返回项目角色，因为项目权限会在访问时实时计算。</p>
 *
 * @param accessToken JWT 访问令牌
 * @param tokenType 令牌类型，固定为 Bearer
 * @param expiresAt 令牌失效时间
 * @param userId 当前用户唯一标识
 * @param username 当前用户名
 * @param systemRoles 当前用户的系统角色
 */
public record LoginResponse(
        String accessToken,
        String tokenType,
        Instant expiresAt,
        UUID userId,
        String username,
        Set<RoleCode> systemRoles) {
}
