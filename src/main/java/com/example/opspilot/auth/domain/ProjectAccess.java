package com.example.opspilot.auth.domain;

import java.util.Set;
import java.util.UUID;

/**
 * 用户在指定项目中的有效访问范围。
 *
 * <p>系统管理员不需要显式项目成员记录，因此其角色集合会包含管理员角色并获得全部项目权限。
 * 普通用户的角色集合来自数据库中的项目成员记录。</p>
 *
 * @param userId 用户唯一标识
 * @param projectId 项目唯一标识
 * @param roles 用户在该项目中的有效角色
 * @param permissions 根据角色策略计算得到的细粒度权限
 */
public record ProjectAccess(
        UUID userId,
        UUID projectId,
        Set<RoleCode> roles,
        Set<PermissionCode> permissions) {
}
