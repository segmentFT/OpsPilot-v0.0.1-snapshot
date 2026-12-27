package com.example.opspilot.common.web;

import com.example.opspilot.common.module.ApplicationModuleCatalog;
import com.example.opspilot.common.module.ApplicationModuleDescriptor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * 提供基础服务探针接口。
 *
 * <p>该接口用于验证应用是否已经成功启动和完成 Spring 上下文初始化。
 * 真实存活状态由 Actuator 健康检查负责；本接口不代表数据库、模型或下游工具均可用。</p>
 */
@RestController
@RequestMapping("/api/v1/system")
public class SystemController {

    private final ApplicationModuleCatalog applicationModuleCatalog;

    /**
     * 创建系统基础接口控制器。
     *
     * @param applicationModuleCatalog 应用模块目录，用于向开发和运维人员展示当前模块边界
     */
    public SystemController(ApplicationModuleCatalog applicationModuleCatalog) {
        this.applicationModuleCatalog = applicationModuleCatalog;
    }

    /**
     * 返回当前应用的基础运行信息。
     *
     * @return 包含服务名称和服务端时间的统一响应
     */
    @GetMapping("/ping")
    public ApiResponse<SystemPingResponse> ping() {
        return ApiResponse.success(new SystemPingResponse("opspilot", Instant.now()));
    }

    /**
     * 查询项目当前定义的业务模块及其建设状态。
     *
     * <p>该接口用于验证模块化单体的包边界已经建立，也便于后续阶段核对模块状态。
     * 返回内容是静态工程元数据，不包含运行环境密钥、数据库配置或内部网络地址。</p>
     *
     * @return 包含全部模块描述信息的统一响应
     */
    @GetMapping("/modules")
    public ApiResponse<List<ApplicationModuleDescriptor>> modules() {
        return ApiResponse.success(applicationModuleCatalog.listModules());
    }

    /**
     * 基础探针响应对象。
     *
     * @param service 服务名称
     * @param serverTime 服务端生成响应的时间
     */
    public record SystemPingResponse(String service, Instant serverTime) {
    }
}
