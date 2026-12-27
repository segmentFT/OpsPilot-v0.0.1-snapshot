package com.example.opspilot.auth.service;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.auth.domain.RoleCode;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 集中维护项目角色到细粒度权限的映射策略。
 *
 * <p>管理员拥有项目成员管理、知识库维护、全部工具和审批能力；开发者可以维护知识库、执行只读工具并申请写操作；
 * 访客仅可读取项目数据。返回集合不可修改，调用方不能在运行时篡改全局策略。</p>
 */
@Component
public class RolePermissionPolicy {

    private static final Map<RoleCode, Set<PermissionCode>> ROLE_PERMISSIONS = createRolePermissions();

    /**
     * 汇总一组角色对应的全部细粒度权限。
     *
     * @param roles 当前用户的有效项目角色
     * @return 不可修改的权限集合
     */
    public Set<PermissionCode> permissionsFor(Set<RoleCode> roles) {
        EnumSet<PermissionCode> permissions = EnumSet.noneOf(PermissionCode.class);
        roles.forEach(role -> permissions.addAll(
                ROLE_PERMISSIONS.getOrDefault(role, Set.of())));
        return Set.copyOf(permissions);
    }

    /**
     * 构造固定的角色权限映射。
     *
     * @return 不可修改的角色权限映射
     */
    private static Map<RoleCode, Set<PermissionCode>> createRolePermissions() {
        EnumMap<RoleCode, Set<PermissionCode>> permissions = new EnumMap<>(RoleCode.class);
        permissions.put(RoleCode.ADMIN, Set.of(PermissionCode.values()));
        permissions.put(RoleCode.DEVELOPER, Set.of(
                PermissionCode.PROJECT_READ,
                PermissionCode.KNOWLEDGE_WRITE,
                PermissionCode.TOOL_READ_EXECUTE,
                PermissionCode.TOOL_WRITE_REQUEST));
        permissions.put(RoleCode.VIEWER, Set.of(PermissionCode.PROJECT_READ));
        return Map.copyOf(permissions);
    }
}
