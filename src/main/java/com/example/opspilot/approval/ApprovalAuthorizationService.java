package com.example.opspilot.approval;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.auth.service.ProjectAuthorizationService;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * 审批模块在处理高风险操作前使用的权限守卫。
 *
 * <p>当前策略仅允许系统管理员或项目管理员做出审批决定。开发者可以提交写工具请求，
 * 但不能批准自己或其他人发起的请求。</p>
 */
@Service
public class ApprovalAuthorizationService {

    private final ProjectAuthorizationService projectAuthorizationService;

    /**
     * 创建审批权限守卫。
     *
     * @param projectAuthorizationService 项目授权服务
     */
    public ApprovalAuthorizationService(ProjectAuthorizationService projectAuthorizationService) {
        this.projectAuthorizationService = projectAuthorizationService;
    }

    /**
     * 校验当前身份能否对指定项目的高风险操作做出审批决定。
     *
     * @param authentication Spring Security 当前认证信息
     * @param projectId 项目唯一标识
     * @throws BusinessException 当前身份没有审批权限时抛出
     */
    public void requireDecisionPermission(Authentication authentication, UUID projectId) {
        if (!projectAuthorizationService.hasPermission(
                authentication,
                projectId,
                PermissionCode.APPROVAL_DECIDE)) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }
}
