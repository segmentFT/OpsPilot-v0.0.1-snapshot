package com.example.opspilot.auth.repository;

import com.example.opspilot.auth.domain.RoleCode;

import java.util.Set;
import java.util.UUID;

/**
 * 项目成员角色持久化接口。
 *
 * <p>普通用户的项目访问范围通过该接口实时读取，因此管理员修改成员角色后无需等待 JWT 过期。</p>
 */
public interface ProjectPermissionRepository {

    /**
     * 查询用户在指定项目中拥有的角色。
     *
     * @param userId 用户唯一标识
     * @param projectId 项目唯一标识
     * @return 项目角色集合；用户不是项目成员时返回空集合
     */
    Set<RoleCode> findRoles(UUID userId, UUID projectId);

    /**
     * 新增或替换用户在指定项目中的唯一角色。
     *
     * @param userId 用户唯一标识
     * @param projectId 项目唯一标识
     * @param roleCode 新项目角色
     */
    void assignRole(UUID userId, UUID projectId, RoleCode roleCode);

    /**
     * 移除用户在指定项目中的成员关系。
     *
     * @param userId 用户唯一标识
     * @param projectId 项目唯一标识
     */
    void removeRole(UUID userId, UUID projectId);

    /**
     * 判断目标项目是否存在。
     *
     * @param projectId 项目唯一标识
     * @return 项目存在时返回 {@code true}
     */
    boolean projectExists(UUID projectId);
}
