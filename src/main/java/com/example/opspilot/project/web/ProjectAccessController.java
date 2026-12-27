package com.example.opspilot.project.web;

import com.example.opspilot.auth.domain.ProjectAccess;
import com.example.opspilot.common.web.ApiResponse;
import com.example.opspilot.project.service.ProjectMembershipService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * 提供项目权限查询和成员角色管理接口。
 *
 * <p>读取权限接口只允许项目成员或系统管理员调用；成员变更接口要求项目管理员权限。
 * 所有权限判断都使用数据库中的最新成员关系。</p>
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
public class ProjectAccessController {

    private final ProjectMembershipService projectMembershipService;

    /**
     * 创建项目访问控制器。
     *
     * @param projectMembershipService 项目成员服务
     */
    public ProjectAccessController(ProjectMembershipService projectMembershipService) {
        this.projectMembershipService = projectMembershipService;
    }

    /**
     * 查询当前登录用户在指定项目中的角色和细粒度权限。
     *
     * @param projectId 项目唯一标识
     * @param authentication Spring Security 当前认证信息
     * @return 当前用户项目访问范围
     */
    @GetMapping("/access/me")
    @PreAuthorize("@projectAuthorization.canRead(authentication, #projectId)")
    public ApiResponse<ProjectAccess> currentAccess(
            @PathVariable UUID projectId,
            Authentication authentication) {
        return ApiResponse.success(projectMembershipService.currentAccess(authentication, projectId));
    }

    /**
     * 新增或替换用户在指定项目中的角色。
     *
     * @param projectId 项目唯一标识
     * @param userId 目标用户唯一标识
     * @param request 目标项目角色
     * @return 更新后的目标用户项目访问范围
     */
    @PutMapping("/members/{userId}")
    @PreAuthorize("@projectAuthorization.canManageMembers(authentication, #projectId)")
    public ApiResponse<ProjectAccess> assignRole(
            @PathVariable UUID projectId,
            @PathVariable UUID userId,
            @Valid @RequestBody AssignProjectRoleRequest request) {
        return ApiResponse.success(projectMembershipService.assignRole(
                projectId,
                userId,
                request.roleCode()));
    }

    /**
     * 移除用户在指定项目中的成员关系。
     *
     * @param projectId 项目唯一标识
     * @param userId 目标用户唯一标识
     * @return 不包含业务数据的成功响应
     */
    @DeleteMapping("/members/{userId}")
    @PreAuthorize("@projectAuthorization.canManageMembers(authentication, #projectId)")
    public ApiResponse<Void> removeRole(
            @PathVariable UUID projectId,
            @PathVariable UUID userId) {
        projectMembershipService.removeRole(projectId, userId);
        return ApiResponse.success(null);
    }
}
