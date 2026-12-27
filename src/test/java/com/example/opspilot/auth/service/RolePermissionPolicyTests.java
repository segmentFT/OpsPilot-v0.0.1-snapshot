package com.example.opspilot.auth.service;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.auth.domain.RoleCode;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 角色权限映射策略测试。
 *
 * <p>测试固定三类角色的权限边界，防止后续增加功能时误将审批或写工具权限授予低权限用户。</p>
 */
class RolePermissionPolicyTests {

    private final RolePermissionPolicy policy = new RolePermissionPolicy();

    /**
     * 验证管理员拥有当前定义的全部项目权限。
     */
    @Test
    void shouldGrantAllPermissionsToAdministrator() {
        assertThat(policy.permissionsFor(Set.of(RoleCode.ADMIN)))
                .containsExactlyInAnyOrder(PermissionCode.values());
    }

    /**
     * 验证开发者可以维护知识库、执行只读工具和申请写操作，但不能管理成员或审批。
     */
    @Test
    void shouldRestrictDeveloperPermissions() {
        assertThat(policy.permissionsFor(Set.of(RoleCode.DEVELOPER)))
                .containsExactlyInAnyOrder(
                        PermissionCode.PROJECT_READ,
                        PermissionCode.KNOWLEDGE_WRITE,
                        PermissionCode.TOOL_READ_EXECUTE,
                        PermissionCode.TOOL_WRITE_REQUEST)
                .doesNotContain(
                        PermissionCode.PROJECT_MEMBER_MANAGE,
                        PermissionCode.APPROVAL_DECIDE);
    }

    /**
     * 验证访客只能读取项目数据。
     */
    @Test
    void shouldGrantViewerReadOnlyProjectAccess() {
        assertThat(policy.permissionsFor(Set.of(RoleCode.VIEWER)))
                .containsExactly(PermissionCode.PROJECT_READ);
    }
}
