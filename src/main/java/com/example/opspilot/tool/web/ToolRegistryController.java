package com.example.opspilot.tool.web;

import com.example.opspilot.common.web.ApiResponse;
import com.example.opspilot.tool.domain.ToolDefinition;
import com.example.opspilot.tool.service.ToolRegistryService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 系统管理员使用的工具注册中心接口。
 *
 * <p>工具定义是全局元数据，不绑定某一个项目，因此由系统管理员统一维护。项目角色只能在
 * 具体项目内获得工具权限，不能通过该接口改变工具的权限和风险边界。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/tools")
@PreAuthorize("hasRole('ADMIN')")
public class ToolRegistryController {

    private final ToolRegistryService toolRegistryService;

    /**
     * 创建工具注册中心接口。
     *
     * @param toolRegistryService 工具注册中心应用服务
     */
    public ToolRegistryController(ToolRegistryService toolRegistryService) {
        this.toolRegistryService = toolRegistryService;
    }

    /**
     * 查询所有工具定义。
     *
     * @return 工具定义列表
     */
    @GetMapping
    public ApiResponse<List<ToolDefinitionResponse>> list() {
        return ApiResponse.success(toolRegistryService.listAll().stream()
                .map(ToolDefinitionResponse::from)
                .toList());
    }

    /**
     * 查询一个工具定义。
     *
     * @param name 工具稳定名称
     * @return 工具定义
     */
    @GetMapping("/{name}")
    public ApiResponse<ToolDefinitionResponse> get(@PathVariable String name) {
        return ApiResponse.success(ToolDefinitionResponse.from(toolRegistryService.get(name)));
    }

    /**
     * 幂等注册或更新工具定义。
     *
     * @param name 工具稳定名称
     * @param request 工具元数据和输入参数 Schema
     * @return 数据库中的最终工具定义
     */
    @PutMapping("/{name}")
    public ApiResponse<ToolDefinitionResponse> register(
            @PathVariable String name,
            @Valid @RequestBody ToolDefinitionRequest request) {
        Instant now = Instant.now();
        ToolDefinition definition = toolRegistryService.register(new ToolDefinition(
                UUID.randomUUID(),
                name,
                request.displayName(),
                request.description(),
                request.inputSchema(),
                request.operationType(),
                request.requiredPermission(),
                request.riskLevel(),
                request.timeoutMillis(),
                request.enabled(),
                now,
                now));
        return ApiResponse.success(ToolDefinitionResponse.from(definition));
    }
}
