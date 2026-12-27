package com.example.opspilot.incident.integration;

/**
 * 外部工单交付失败的内部异常。
 *
 * <p>异常只携带可以写入审批失败摘要的中文信息，不保存下游响应正文、令牌或完整 URL。
 * 外部协议客户端应在抛出前把异常类型记录到链路系统，并避免记录认证信息或原始响应正文。</p>
 */
public class IncidentDeliveryException extends RuntimeException {

    private final String outcome;

    /**
     * 创建带稳定结果分类的交付异常。
     *
     * @param outcome timeout、unavailable、invalid_response 或 unmapped_project 等稳定分类
     * @param safeMessage 可向审批调用方展示的安全信息
     */
    public IncidentDeliveryException(String outcome, String safeMessage) {
        super(safeMessage);
        this.outcome = outcome;
    }

    /**
     * 返回用于低基数指标的稳定结果分类。
     *
     * @return 结果分类
     */
    public String outcome() {
        return outcome;
    }
}
