package com.example.opspilot.common.error;

/**
 * OpsPilot 业务异常。
 *
 * <p>用于表达可以安全返回给客户端的业务失败，例如资源不存在或请求参数不符合业务约束。
 * 不应使用该异常包装密码、令牌、SQL 或下游服务的完整敏感响应。</p>
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    /**
     * 创建带错误码的业务异常。
     *
     * @param errorCode 对外稳定的错误码
     */
    public BusinessException(ErrorCode errorCode) {
        super(errorCode.message());
        this.errorCode = errorCode;
    }

    /**
     * 使用指定的安全提示创建业务异常。
     *
     * <p>自定义提示只能包含允许暴露给客户端的业务信息，不能包含 SQL、密钥、令牌、
     * 内部地址或下游系统的原始错误响应。</p>
     *
     * @param errorCode 对外稳定的错误码
     * @param safeMessage 可以安全返回给客户端的中文错误说明
     */
    public BusinessException(ErrorCode errorCode, String safeMessage) {
        super(safeMessage);
        this.errorCode = errorCode;
    }

    /**
     * 获取该业务异常对应的错误码。
     *
     * @return 错误码
     */
    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
