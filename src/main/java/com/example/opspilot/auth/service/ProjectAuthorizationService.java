package com.example.opspilot.auth.service;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.auth.domain.ProjectAccess;
import com.example.opspilot.auth.domain.RoleCode;
import com.example.opspilot.auth.repository.ProjectPermissionRepository;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.UUID;

/**
 * 计算当前身份在指定项目中的实时权限。
 *
 * <p>系统管理员对全部项目拥有管理员权限；普通用户的项目角色每次从数据库读取。
 * 该服务以固定 Bean 名称暴露，便于控制器通过 {@code @PreAuthorize} 调用。</p>
 */
@Service("projectAuthorization")
public class ProjectAuthorizationService {

    private final ProjectPermissionRepository projectPermissionRepository;
    private final RolePermissionPolicy rolePermissionPolicy;

    /**
     * 创建项目授权服务。
     *
     * @param projectPermissionRepository 项目成员角色仓储
     * @param rolePermissionPolicy 角色权限映射策略
     */
    public ProjectAuthorizationService(
            ProjectPermissionRepository projectPermissionRepository,
            RolePermissionPolicy rolePermissionPolicy) {
        this.projectPermissionRepository = projectPermissionRepository;
        this.rolePermissionPolicy = rolePermissionPolicy;
    }

    /**
     * 获取当前身份在目标项目中的角色和权限快照。
     *
     * @param authentication Spring Security 当前认证信息
     * @param projectId 项目唯一标识
     * @return 项目访问范围
     * @throws BusinessException 身份无效或项目不存在时抛出
     */
    public ProjectAccess accessFor(Authentication authentication, UUID projectId) {
        if (!projectPermissionRepository.projectExists(projectId)) {
            throw new BusinessException(ErrorCode.PROJECT_NOT_FOUND);
        }
        UUID userId = currentUserId(authentication);
        Set<RoleCode> roles = isSystemAdministrator(authentication)
                ? Set.of(RoleCode.ADMIN)
                : projectPermissionRepository.findRoles(userId, projectId);
        return new ProjectAccess(userId, projectId, roles, rolePermissionPolicy.permissionsFor(roles));
    }

    /**
     * 判断当前身份是否能够读取指定项目。
     *
     * @param authentication Spring Security 当前认证信息
     * @param projectId 项目唯一标识
     * @return 具有项目读取权限时返回 {@code true}
     */
    public boolean canRead(Authentication authentication, UUID projectId) {
        return hasPermission(authentication, projectId, PermissionCode.PROJECT_READ);
    }

    /**
     * 判断当前身份是否能够管理指定项目的成员。
     *
     * @param authentication Spring Security 当前认证信息
     * @param projectId 项目唯一标识
     * @return 具有成员管理权限时返回 {@code true}
     */
    public boolean canManageMembers(Authentication authentication, UUID projectId) {
        return hasPermission(authentication, projectId, PermissionCode.PROJECT_MEMBER_MANAGE);
    }

    /**
     * 判断当前身份是否能够维护指定项目的知识库。
     *
     * <p>该权限允许上传文档和重试导入任务，但不改变项目成员关系或执行外部系统工具。</p>
     *
     * @param authentication Spring Security 当前认证信息
     * @param projectId 项目唯一标识
     * @return 具有知识库写权限时返回 {@code true}
     */
    public boolean canManageKnowledge(Authentication authentication, UUID projectId) {
        return hasPermission(authentication, projectId, PermissionCode.KNOWLEDGE_WRITE);
    }

    /**
     * 判断当前身份是否拥有指定项目权限。
     *
     * <p>该方法供方法级安全表达式使用。项目不存在或身份格式无效时返回拒绝，
     * 具体业务接口主动查询权限快照时仍会返回明确的资源不存在错误。</p>
     *
     * @param authentication Spring Security 当前认证信息
     * @param projectId 项目唯一标识
     * @param permissionCode 待判断权限
     * @return 具有权限时返回 {@code true}
     */
    public boolean hasPermission(
            Authentication authentication,
            UUID projectId,
            PermissionCode permissionCode) {
        try {
            return accessFor(authentication, projectId).permissions().contains(permissionCode);
        } catch (BusinessException | IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * 从 JWT 主体标识中解析当前用户唯一标识。
     *
     * @param authentication Spring Security 当前认证信息
     * @return 当前用户唯一标识
     * @throws BusinessException 未认证或主体不是合法 UUID 时抛出
     */
    public UUID currentUserId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        try {
            return UUID.fromString(authentication.getName());
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
    }

    /**
     * 判断当前认证信息是否包含系统管理员角色。
     *
     * @param authentication Spring Security 当前认证信息
     * @return 是系统管理员时返回 {@code true}
     */
    private boolean isSystemAdministrator(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }
}
