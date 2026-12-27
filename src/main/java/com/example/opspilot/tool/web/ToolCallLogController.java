package com.example.opspilot.tool.web;

import com.example.opspilot.common.web.ApiResponse;
import com.example.opspilot.tool.service.ToolCallLogService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理员工具调用日志查询接口。
 */
@RestController
@RequestMapping("/api/v1/admin/tool-calls")
public class ToolCallLogController {

    private final ToolCallLogService service;

    /**
     * 创建工具调用日志控制器。
     *
     * @param service 工具调用日志服务
     */
    public ToolCallLogController(ToolCallLogService service) {
        this.service = service;
    }

    /**
     * 查询最近工具调用日志。
     *
     * @param toolName 可选工具名称
     * @param status 可选状态
     * @param traceId 可选 OpenTelemetry 链路标识
     * @param limit 最大返回数量
     * @return 工具调用日志列表
     */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<ToolCallLogResponse>> recent(
            @RequestParam(required = false) String toolName,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String traceId,
            @RequestParam(required = false) Integer limit) {
        return ApiResponse.success(service.recent(toolName, status, traceId, limit).stream()
                .map(ToolCallLogResponse::from)
                .toList());
    }
}
