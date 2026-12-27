package com.example.opspilot.tool;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.auth.service.ProjectAuthorizationService;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.tool.domain.ToolDefinition;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * 工具中心调用前使用的权限守卫。
 *
 * <p>后续每个真实工具适配器必须在执行前调用该服务。只读操作要求只读工具权限，
 * 写操作只允许创建审批请求，并不代表已经获得实际执行许可。</p>
 */
@Service
public class ToolAuthorizationService {

    private final ProjectAuthorizationService projectAuthorizationService;

    /**
     * 创建工具权限守卫。
     *
     * @param projectAuthorizationService 项目授权服务
     */
    public ToolAuthorizationService(ProjectAuthorizationService projectAuthorizationService) {
        this.projectAuthorizationService = projectAuthorizationService;
    }

    /**
     * 校验当前身份能否在指定项目发起目标类型的工具操作。
     *
     * @param authentication Spring Security 当前认证信息
     * @param projectId 项目唯一标识
     * @param operationType 工具操作类型
     * @throws BusinessException 当前身份没有所需工具权限时抛出
     */
    public void requirePermission(
            Authentication authentication,
            UUID projectId,
            ToolOperationType operationType) {
        PermissionCode requiredPermission = operationType == ToolOperationType.READ_ONLY
                ? PermissionCode.TOOL_READ_EXECUTE
                : PermissionCode.TOOL_WRITE_REQUEST;
        if (!projectAuthorizationService.hasPermission(authentication, projectId, requiredPermission)) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }

    /**
     * 按注册中心声明的权限校验具体工具。
     *
     * <p>工具定义中的权限是注册元数据，注册中心已经保证它与操作类型一致。执行适配器应优先
     * 调用该重载，从而避免每个适配器重复维护工具名称到权限的映射。</p>
     *
     * @param authentication Spring Security 当前认证信息
     * @param projectId 项目唯一标识
     * @param definition 已通过注册中心校验的工具定义
     * @throws BusinessException 当前身份没有工具所需权限时抛出
     */
    public void requirePermission(
            Authentication authentication,
            UUID projectId,
            ToolDefinition definition) {
        if (definition == null || !projectAuthorizationService.hasPermission(
                authentication,
                projectId,
                definition.requiredPermission())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }
}
