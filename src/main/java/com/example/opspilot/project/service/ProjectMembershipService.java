package com.example.opspilot.project.service;

import com.example.opspilot.auth.domain.ProjectAccess;
import com.example.opspilot.auth.domain.RoleCode;
import com.example.opspilot.auth.repository.ProjectPermissionRepository;
import com.example.opspilot.auth.service.ProjectAuthorizationService;
import com.example.opspilot.auth.service.RolePermissionPolicy;
import com.example.opspilot.auth.service.UserAdministrationService;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * 管理项目成员关系并查询当前用户的项目权限。
 *
 * <p>控制器负责通过方法级安全规则验证操作者是否具有成员管理权限，服务层负责确认目标项目和用户存在，
 * 然后以幂等方式新增、替换或移除项目角色。</p>
 */
@Service
public class ProjectMembershipService {

    private final ProjectPermissionRepository projectPermissionRepository;
    private final UserAdministrationService userAdministrationService;
    private final ProjectAuthorizationService projectAuthorizationService;
    private final RolePermissionPolicy rolePermissionPolicy;

    /**
     * 创建项目成员服务。
     *
     * @param projectPermissionRepository 项目权限仓储
     * @param userAdministrationService 用户查询服务
     * @param projectAuthorizationService 项目授权服务
     * @param rolePermissionPolicy 角色权限映射策略
     */
    public ProjectMembershipService(
            ProjectPermissionRepository projectPermissionRepository,
            UserAdministrationService userAdministrationService,
            ProjectAuthorizationService projectAuthorizationService,
            RolePermissionPolicy rolePermissionPolicy) {
        this.projectPermissionRepository = projectPermissionRepository;
        this.userAdministrationService = userAdministrationService;
        this.projectAuthorizationService = projectAuthorizationService;
        this.rolePermissionPolicy = rolePermissionPolicy;
    }

    /**
     * 新增或替换用户在项目中的唯一角色。
     *
     * @param projectId 项目唯一标识
     * @param userId 目标用户唯一标识
     * @param roleCode 新项目角色
     * @return 更新后的目标用户项目访问范围
     * @throws BusinessException 项目或用户不存在时抛出
     */
    @Transactional
    public ProjectAccess assignRole(UUID projectId, UUID userId, RoleCode roleCode) {
        ensureProjectExists(projectId);
        userAdministrationService.getUser(userId);
        projectPermissionRepository.assignRole(userId, projectId, roleCode);
        return new ProjectAccess(
                userId,
                projectId,
                java.util.Set.of(roleCode),
                rolePermissionPolicy.permissionsFor(java.util.Set.of(roleCode)));
    }

    /**
     * 移除用户在项目中的成员关系。
     *
     * @param projectId 项目唯一标识
     * @param userId 目标用户唯一标识
     * @throws BusinessException 项目或用户不存在时抛出
     */
    @Transactional
    public void removeRole(UUID projectId, UUID userId) {
        ensureProjectExists(projectId);
        userAdministrationService.getUser(userId);
        projectPermissionRepository.removeRole(userId, projectId);
    }

    /**
     * 查询当前认证身份在指定项目中的实时权限。
     *
     * @param authentication Spring Security 当前认证信息
     * @param projectId 项目唯一标识
     * @return 当前用户项目访问范围
     */
    public ProjectAccess currentAccess(Authentication authentication, UUID projectId) {
        return projectAuthorizationService.accessFor(authentication, projectId);
    }

    /**
     * 确认目标项目存在，避免将数据库外键异常直接暴露给接口调用方。
     *
     * @param projectId 项目唯一标识
     * @throws BusinessException 项目不存在时抛出
     */
    private void ensureProjectExists(UUID projectId) {
        if (!projectPermissionRepository.projectExists(projectId)) {
            throw new BusinessException(ErrorCode.PROJECT_NOT_FOUND);
        }
    }
}
