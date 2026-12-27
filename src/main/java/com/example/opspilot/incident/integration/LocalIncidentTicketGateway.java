package com.example.opspilot.incident.integration;

import com.example.opspilot.approval.domain.ApprovalTask;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 仅使用 OpsPilot 本地工单投影的交付网关。
 *
 * <p>本地模式没有网络副作用，仍通过与外部模式相同的接口返回确认结果，使审批执行器和 API
 * 响应保持一致。该模式也是未配置外部平台时的安全默认值。</p>
 */
@Component
@ConditionalOnProperty(
        prefix = "opspilot.incident",
        name = "mode",
        havingValue = "local",
        matchIfMissing = true)
public class LocalIncidentTicketGateway implements IncidentTicketGateway {

    /**
     * 返回本地交付系统名称。
     *
     * @return {@code local}
     */
    @Override
    public String provider() {
        return "local";
    }

    /**
     * 本地模式使用 OpsPilot 项目标识作为投影范围。
     *
     * @param projectId OpsPilot 项目标识
     * @return 项目标识字符串
     */
    @Override
    public String externalProjectKey(UUID projectId) {
        return projectId == null ? "" : projectId.toString();
    }

    /**
     * 确认本地工单投影可直接视为交付成功。
     *
     * @param task 已通过审批的任务
     * @param sourceKey 稳定来源键
     * @return 本地 OPEN 工单引用
     */
    @Override
    public IncidentTicketReference createOrFind(ApprovalTask task, String sourceKey) {
        return new IncidentTicketReference(
                provider(),
                externalProjectKey(task.projectId()),
                null,
                null,
                "OPEN",
                null,
                false);
    }
}
