package com.example.opspilot.common.web;

import com.example.opspilot.common.module.DefaultApplicationModuleCatalog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 系统基础接口控制器测试。
 *
 * <p>测试使用独立 MockMvc 环境验证接口协议，不依赖数据库、Redis 或完整 Spring 上下文。</p>
 */
class SystemControllerTests {

    private MockMvc mockMvc;

    /**
     * 在每个测试执行前创建仅包含系统控制器的 MVC 测试环境。
     */
    @BeforeEach
    void setUp() {
        var controller = new SystemController(new DefaultApplicationModuleCatalog());
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    /**
     * 验证基础探针返回统一成功响应和固定服务名称。
     *
     * @throws Exception 当 MockMvc 无法执行请求时抛出测试异常
     */
    @Test
    void shouldReturnSystemPingResponse() throws Exception {
        mockMvc.perform(get("/api/v1/system/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.service").value("opspilot"));
    }

    /**
     * 验证模块查询接口返回第一实现步骤建立的全部模块。
     *
     * @throws Exception 当 MockMvc 无法执行请求时抛出测试异常
     */
    @Test
    void shouldReturnApplicationModules() throws Exception {
        mockMvc.perform(get("/api/v1/system/modules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(9))
                .andExpect(jsonPath("$.data[0].code").value("auth"))
                .andExpect(jsonPath("$.data[0].status").value("IMPLEMENTED"));
    }
}
