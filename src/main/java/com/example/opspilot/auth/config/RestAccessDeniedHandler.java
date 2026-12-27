package com.example.opspilot.auth.config;

import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.common.web.ApiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 将权限不足异常转换为统一 JSON 错误响应。
 *
 * <p>响应不会说明缺失的内部角色或权限规则，避免调用方利用错误信息枚举系统授权结构。</p>
 */
@Component
public class RestAccessDeniedHandler implements AccessDeniedHandler {

    private final ObjectMapper objectMapper;

    /**
     * 创建权限不足处理器。
     *
     * @param objectMapper Spring 管理的 JSON 序列化器
     */
    public RestAccessDeniedHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 返回 HTTP 403 和统一权限不足响应。
     *
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @param accessDeniedException Spring Security 捕获的授权异常
     * @throws IOException 写入响应失败时抛出
     * @throws ServletException Servlet 容器处理失败时抛出
     */
    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException) throws IOException, ServletException {
        response.setStatus(ErrorCode.ACCESS_DENIED.httpStatus().value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
                response.getWriter(),
                ApiResponse.failure(ErrorCode.ACCESS_DENIED.code(), ErrorCode.ACCESS_DENIED.message()));
    }
}
