package com.example.opspilot.incident.domain;

/**
 * OpsPilot 本地工单投影的外部交付状态。
 */
public enum IncidentDeliveryStatus {
    /** 已预留本地记录，外部请求尚未得到可确认结果。 */
    PENDING,
    /** 外部或本地工单已经确认创建，并已保存稳定引用。 */
    DELIVERED,
    /** 最近一次交付失败，可以使用原审批任务安全重试。 */
    FAILED
}
