package com.example.opspilot.common.web;

import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * 全局异常处理器。
 *
 * <p>该类把常见参数错误和业务异常转换为统一响应，同时记录未预期异常的服务端日志。
 * 返回内容不包含堆栈、数据库连接信息、密钥或模型内部思维链。</p>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 处理服务层主动抛出的业务异常。
     *
     * @param exception 包含稳定错误码的业务异常
     * @return 面向客户端的业务失败响应
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusinessException(BusinessException exception) {
        return ResponseEntity.status(exception.getErrorCode().httpStatus())
                .body(ApiResponse.failure(exception.getErrorCode().code(), exception.getMessage()));
    }

    /**
     * 处理请求体字段校验失败。
     *
     * @param exception Spring MVC 参数校验异常
     * @return 不包含内部实现细节的参数错误响应
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodArgumentNotValidException(
            MethodArgumentNotValidException exception) {
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure(ErrorCode.INVALID_REQUEST.code(), "请求参数校验失败"));
    }

    /**
     * 处理路径参数或查询参数校验失败。
     *
     * @param exception 参数约束异常
     * @return 参数错误响应
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolationException(
            ConstraintViolationException exception) {
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure(ErrorCode.INVALID_REQUEST.code(), "请求参数校验失败"));
    }

    /**
     * 处理请求体无法解析的情况，例如 JSON 格式错误或角色枚举值不存在。
     *
     * @param exception Spring MVC 请求体解析异常
     * @return 不暴露底层 Jackson 类型信息的参数错误响应
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleHttpMessageNotReadableException(
            HttpMessageNotReadableException exception) {
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure(ErrorCode.INVALID_REQUEST.code(), "请求体格式不正确"));
    }

    /**
     * 处理 Servlet 容器在控制器执行前拒绝超大上传文件的情况。
     *
     * @param exception Spring Multipart 文件大小超限异常
     * @return 知识库文件过大响应
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleMaxUploadSizeExceededException(
            MaxUploadSizeExceededException exception) {
        return ResponseEntity.status(ErrorCode.KNOWLEDGE_FILE_TOO_LARGE.httpStatus())
                .body(ApiResponse.failure(
                        ErrorCode.KNOWLEDGE_FILE_TOO_LARGE.code(),
                        ErrorCode.KNOWLEDGE_FILE_TOO_LARGE.message()));
    }

    /**
     * 处理方法级授权拒绝。
     *
     * <p>控制器上的 {@code @PreAuthorize} 会在方法调用前抛出该异常，显式处理可以保证
     * 权限不足始终返回 403，而不会落入通用异常处理成为 500。</p>
     *
     * @param exception Spring Security 权限不足异常
     * @return 统一权限不足响应
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDeniedException(AccessDeniedException exception) {
        return ResponseEntity.status(ErrorCode.ACCESS_DENIED.httpStatus())
                .body(ApiResponse.failure(ErrorCode.ACCESS_DENIED.code(), ErrorCode.ACCESS_DENIED.message()));
    }

    /**
     * 处理方法级安全检查发现当前线程没有认证信息的情况。
     *
     * @param exception Spring Security 缺少认证凭据异常
     * @return 统一未登录响应
     */
    @ExceptionHandler(AuthenticationCredentialsNotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthenticationCredentialsNotFoundException(
            AuthenticationCredentialsNotFoundException exception) {
        return ResponseEntity.status(ErrorCode.UNAUTHORIZED.httpStatus())
                .body(ApiResponse.failure(ErrorCode.UNAUTHORIZED.code(), ErrorCode.UNAUTHORIZED.message()));
    }

    /**
     * 兜底处理未预期异常。
     *
     * @param exception 未预期的异常
     * @return 通用服务错误响应
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpectedException(Exception exception) {
        log.error("发生未预期的服务异常", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.failure(ErrorCode.INTERNAL_ERROR.code(), ErrorCode.INTERNAL_ERROR.message()));
    }
}
