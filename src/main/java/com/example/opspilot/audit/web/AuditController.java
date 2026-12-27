package com.example.opspilot.audit.web;

import com.example.opspilot.audit.service.AuditService;
import com.example.opspilot.common.web.ApiResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 系统管理员审计查询接口。
 *
 * <p>审计内容可能包含内部资源标识和故障摘要，因此只允许系统管理员查询，
 * 并且服务层仍然会限制返回数量。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/audit")
public class AuditController {

    private final AuditService auditService;

    /**
     * 创建审计查询控制器。
     *
     * @param auditService 审计应用服务
     */
    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    /**
     * 查询最近审计事件。
     *
     * @param limit 最大返回数量
     * @return 最近审计事件列表
     */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<AuditEventResponse>> recent(
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID actorId,
            @RequestParam(required = false) String resourceType,
            @RequestParam(required = false) String traceId) {
        return ApiResponse.success(auditService.recent(
                        limit, projectId, actorId, resourceType, traceId).stream()
                .map(AuditEventResponse::from)
                .toList());
    }
}
