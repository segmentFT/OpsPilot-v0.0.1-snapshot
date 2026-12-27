package com.example.opspilot.incident.integration;

/**
 * 外部工单系统返回的稳定引用。
 *
 * @param provider 外部系统稳定名称，例如 gitlab 或 local
 * @param externalProjectKey 外部项目标识
 * @param externalId 外部系统全局标识，可以为空
 * @param externalKey 面向用户展示的项目内编号，可以为空
 * @param status 外部工单状态
 * @param url 外部工单页面地址，可以为空
 * @param reused 是否通过来源标记找到了既有工单
 */
public record IncidentTicketReference(
        String provider,
        String externalProjectKey,
        String externalId,
        String externalKey,
        String status,
        String url,
        boolean reused) {
}
