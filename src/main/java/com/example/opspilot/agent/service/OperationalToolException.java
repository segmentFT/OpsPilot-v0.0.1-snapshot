package com.example.opspilot.agent.service;

/**
 * 实时运维数据源调用失败时使用的安全异常。
 *
 * <p>异常只携带稳定错误码、允许返回给 Agent 的中文摘要以及数据库认可的调用状态，
 * 不保存或暴露 HTTP 响应正文、查询密钥、原始查询语句和内部网络地址。</p>
 *
 */
public class OperationalToolException extends RuntimeException {

    private final String errorCode;
    private final String safeMessage;
    private final String logStatus;

    /**
     * 创建携带安全结果摘要的运维工具异常。
     *
     * @param errorCode 稳定错误码
     * @param safeMessage 安全中文提示
     * @param logStatus 工具调用日志状态
     */
    public OperationalToolException(String errorCode, String safeMessage, String logStatus) {
        super(safeMessage);
        this.errorCode = errorCode;
        this.safeMessage = safeMessage;
        this.logStatus = logStatus;
    }

    /**
     * 获取对模型可见的稳定错误码。
     *
     * @return 错误码
     */
    public String errorCode() {
        return errorCode;
    }

    /**
     * 获取不包含下游原始响应的安全错误摘要。
     *
     * @return 中文提示
     */
    public String safeMessage() {
        return safeMessage;
    }

    /**
     * 获取数据库约束允许的工具审计状态。
     *
     * @return FAILED 或 TIMEOUT
     */
    public String logStatus() {
        return logStatus;
    }

    /**
     * 创建不可用数据源异常。
     *
     * @return 安全的实时数据源不可用异常
     */
    public static OperationalToolException sourceUnavailable() {
        return new OperationalToolException(
                "OPERATIONAL_SOURCE_UNAVAILABLE",
                "实时运维数据源暂时不可用，本次分析未取得该数据源的证据",
                "FAILED");
    }

    /**
     * 创建超时异常。
     *
     * @return 安全的实时数据源超时异常
     */
    public static OperationalToolException sourceTimeout() {
        return new OperationalToolException(
                "OPERATIONAL_SOURCE_TIMEOUT",
                "实时运维数据查询超时，本次分析未取得该数据源的证据",
                "TIMEOUT");
    }

    /**
     * 创建当前项目或服务没有数据源映射的异常。
     *
     * @return 安全的映射缺失异常
     */
    public static OperationalToolException serviceNotMapped() {
        return new OperationalToolException(
                "OPERATIONAL_SERVICE_NOT_MAPPED",
                "该项目下的服务尚未配置实时数据源映射，不能查询线上数据",
                "FAILED");
    }

    /**
     * 创建请求指标不在受控目录中的异常。
     *
     * @return 安全的指标目录异常
     */
    public static OperationalToolException metricNotAllowed() {
        return new OperationalToolException(
                "OPERATIONAL_METRIC_NOT_ALLOWED",
                "请求的指标不在受控查询目录中，未执行任意 PromQL 查询",
                "FAILED");
    }
}
