package com.example.opspilot.approval.web;

import com.example.opspilot.approval.service.ApprovalExecutionService;
import com.example.opspilot.approval.service.ApprovalTaskService;
import com.example.opspilot.common.web.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 项目范围内的高风险操作审批接口。
 *
 * <p>创建和执行要求用户拥有写工具申请权限，批准和拒绝要求项目审批权限。
 * 具体权限由服务层实时读取项目成员关系，避免仅依赖可能过期的令牌声明。</p>
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/approvals")
public class ApprovalController {

    private final ApprovalTaskService approvalTaskService;
    private final ApprovalExecutionService approvalExecutionService;

    /**
     * 创建审批接口控制器。
     *
     * @param approvalTaskService 审批任务服务
     * @param approvalExecutionService 获批工具执行服务
     */
    public ApprovalController(
            ApprovalTaskService approvalTaskService,
            ApprovalExecutionService approvalExecutionService) {
        this.approvalTaskService = approvalTaskService;
        this.approvalExecutionService = approvalExecutionService;
    }

    /**
     * 创建或幂等返回一个高风险工具审批任务。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param request 工具名称、参数、摘要和幂等键
     * @return 新建或已存在的审批任务
     */
    @PostMapping
    public ApiResponse<ApprovalTaskResponse> create(
            Authentication authentication,
            @PathVariable UUID projectId,
            @Valid @RequestBody CreateApprovalRequest request) {
        return ApiResponse.success(ApprovalTaskResponse.from(approvalTaskService.create(
                authentication,
                projectId,
                request.toolName(),
                request.arguments(),
                request.requestSummary(),
                request.idempotencyKey())));
    }

    /**
     * 查询项目最近的审批任务。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @return 最近审批任务列表
     */
    @GetMapping
    public ApiResponse<List<ApprovalTaskResponse>> list(
            Authentication authentication,
            @PathVariable UUID projectId) {
        return ApiResponse.success(approvalTaskService.list(authentication, projectId).stream()
                .map(ApprovalTaskResponse::from)
                .toList());
    }

    /**
     * 查询项目中的一个审批任务。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @return 审批任务详情
     */
    @GetMapping("/{taskId}")
    public ApiResponse<ApprovalTaskResponse> get(
            Authentication authentication,
            @PathVariable UUID projectId,
            @PathVariable UUID taskId) {
        return ApiResponse.success(ApprovalTaskResponse.from(
                approvalTaskService.get(authentication, projectId, taskId)));
    }

    /**
     * 批准一个待决策高风险操作。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @param request 可选审批理由
     * @return 更新后的审批任务
     */
    @PostMapping("/{taskId}/approve")
    public ApiResponse<ApprovalTaskResponse> approve(
            Authentication authentication,
            @PathVariable UUID projectId,
            @PathVariable UUID taskId,
            @Valid @RequestBody ApprovalDecisionRequest request) {
        return ApiResponse.success(ApprovalTaskResponse.from(
                approvalTaskService.approve(authentication, projectId, taskId, request.reason())));
    }

    /**
     * 拒绝一个待决策高风险操作。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @param request 必填拒绝理由
     * @return 更新后的审批任务
     */
    @PostMapping("/{taskId}/reject")
    public ApiResponse<ApprovalTaskResponse> reject(
            Authentication authentication,
            @PathVariable UUID projectId,
            @PathVariable UUID taskId,
            @Valid @RequestBody ApprovalDecisionRequest request) {
        return ApiResponse.success(ApprovalTaskResponse.from(
                approvalTaskService.reject(authentication, projectId, taskId, request.reason())));
    }

    /**
     * 领取并执行一个已经批准的高风险工具任务。
     *
     * <p>请求体故意为空，实际工具参数只能来自审批记录。</p>
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param taskId 审批任务标识
     * @return 成功执行或此前已经成功执行的任务
     */
    @PostMapping("/{taskId}/execute")
    public ApiResponse<ApprovalTaskResponse> execute(
            Authentication authentication,
            @PathVariable UUID projectId,
            @PathVariable UUID taskId) {
        return ApiResponse.success(ApprovalTaskResponse.from(
                approvalExecutionService.execute(authentication, projectId, taskId)));
    }
}
