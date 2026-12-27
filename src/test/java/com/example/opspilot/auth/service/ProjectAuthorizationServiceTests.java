package com.example.opspilot.auth.service;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.auth.domain.RoleCode;
import com.example.opspilot.auth.repository.ProjectPermissionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 项目实时授权服务单元测试。
 *
 * <p>测试系统管理员跨项目能力和普通用户按数据库项目角色授权的核心安全边界。</p>
 */
class ProjectAuthorizationServiceTests {

    private ProjectPermissionRepository projectPermissionRepository;
    private ProjectAuthorizationService authorizationService;

    /**
     * 在每个测试前创建项目权限仓储替身和真实权限策略。
     */
    @BeforeEach
    void setUp() {
        projectPermissionRepository = mock(ProjectPermissionRepository.class);
        authorizationService = new ProjectAuthorizationService(
                projectPermissionRepository,
                new RolePermissionPolicy());
    }

    /**
     * 验证系统管理员不需要项目成员记录即可管理任意存在的项目。
     */
    @Test
    void shouldGrantSystemAdministratorAllProjectPermissions() {
        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(projectPermissionRepository.projectExists(projectId)).thenReturn(true);
        TestingAuthenticationToken authentication = new TestingAuthenticationToken(
                userId.toString(),
                null,
                "ROLE_ADMIN");

        assertThat(authorizationService.canManageMembers(authentication, projectId)).isTrue();
        assertThat(authorizationService.hasPermission(
                authentication,
                projectId,
                PermissionCode.APPROVAL_DECIDE)).isTrue();
    }

    /**
     * 验证开发者权限来自数据库项目角色，且不能获得审批权限。
     */
    @Test
    void shouldLoadDeveloperRoleFromProjectMembership() {
        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(projectPermissionRepository.projectExists(projectId)).thenReturn(true);
        when(projectPermissionRepository.findRoles(userId, projectId))
                .thenReturn(Set.of(RoleCode.DEVELOPER));
        TestingAuthenticationToken authentication = new TestingAuthenticationToken(
                userId.toString(),
                null);
        authentication.setAuthenticated(true);

        assertThat(authorizationService.hasPermission(
                authentication,
                projectId,
                PermissionCode.TOOL_READ_EXECUTE)).isTrue();
        assertThat(authorizationService.hasPermission(
                authentication,
                projectId,
                PermissionCode.APPROVAL_DECIDE)).isFalse();
    }

    /**
     * 验证不属于项目的普通用户不能读取项目数据。
     */
    @Test
    void shouldDenyUserWithoutProjectMembership() {
        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(projectPermissionRepository.projectExists(projectId)).thenReturn(true);
        when(projectPermissionRepository.findRoles(userId, projectId)).thenReturn(Set.of());
        TestingAuthenticationToken authentication = new TestingAuthenticationToken(
                userId.toString(),
                null);
        authentication.setAuthenticated(true);

        assertThat(authorizationService.canRead(authentication, projectId)).isFalse();
    }
}
