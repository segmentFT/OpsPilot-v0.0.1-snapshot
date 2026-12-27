package com.example.opspilot.incident;

import com.example.opspilot.approval.domain.ApprovalStatus;
import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.incident.domain.IncidentDeliveryStatus;
import com.example.opspilot.incident.domain.IncidentTicket;
import com.example.opspilot.incident.integration.IncidentDeliveryException;
import com.example.opspilot.incident.integration.IncidentTicketGateway;
import com.example.opspilot.incident.integration.IncidentTicketReference;
import com.example.opspilot.incident.repository.IncidentTicketRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 获批工单执行器的本地投影、外部交付和失败重试状态测试。
 */
class IncidentCreateApprovedToolExecutorTests {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");

    /**
     * 验证本地投影已经确认交付时直接返回原引用，不重复访问外部系统。
     */
    @Test
    void returnsPreviouslyDeliveredTicketWithoutCallingGateway() {
        IncidentTicketRepository repository = mock(IncidentTicketRepository.class);
        IncidentTicketGateway gateway = mock(IncidentTicketGateway.class);
        ApprovalTask task = task();
        IncidentTicket delivered = ticket(task, IncidentDeliveryStatus.DELIVERED, "9001", "#42");
        when(gateway.provider()).thenReturn("gitlab");
        when(gateway.externalProjectKey(task.projectId())).thenReturn("123");
        when(repository.reserve(eq(task), eq("GITLAB"), eq("gitlab"), eq("123"), any(), eq(NOW)))
                .thenReturn(delivered);
        IncidentCreateApprovedToolExecutor executor = executor(repository, gateway);

        var result = executor.execute(task);

        assertThat(result.path("externalTicketKey").asText()).isEqualTo("#42");
        assertThat(result.path("reused").asBoolean()).isTrue();
        verify(gateway, never()).createOrFind(any(), any());
    }

    /**
     * 验证外部调用失败会把本地投影标记为 FAILED，并返回可重试的审批执行失败。
     */
    @Test
    void marksProjectionFailedWhenExternalDeliveryFails() {
        IncidentTicketRepository repository = mock(IncidentTicketRepository.class);
        IncidentTicketGateway gateway = mock(IncidentTicketGateway.class);
        ApprovalTask task = task();
        when(gateway.provider()).thenReturn("gitlab");
        when(gateway.externalProjectKey(task.projectId())).thenReturn("123");
        when(repository.reserve(eq(task), eq("GITLAB"), eq("gitlab"), eq("123"), any(), eq(NOW)))
                .thenReturn(ticket(task, IncidentDeliveryStatus.PENDING, null, null));
        when(gateway.createOrFind(eq(task), any()))
                .thenThrow(new IncidentDeliveryException("timeout", "GitLab 工单服务请求超时，请重试"));
        IncidentCreateApprovedToolExecutor executor = executor(repository, gateway);

        assertThatThrownBy(() -> executor.execute(task))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请求超时");
        verify(repository).markFailed(task.id(), "GitLab 工单服务请求超时，请重试", NOW);
    }

    /**
     * 验证外部创建成功后保存引用并返回交付结果。
     */
    @Test
    void persistsExternalReferenceAfterSuccessfulDelivery() {
        IncidentTicketRepository repository = mock(IncidentTicketRepository.class);
        IncidentTicketGateway gateway = mock(IncidentTicketGateway.class);
        ApprovalTask task = task();
        IncidentTicket pending = ticket(task, IncidentDeliveryStatus.PENDING, null, null);
        IncidentTicket delivered = ticket(task, IncidentDeliveryStatus.DELIVERED, "9001", "#42");
        IncidentTicketReference reference = new IncidentTicketReference(
                "gitlab", "123", "9001", "#42", "OPENED",
                "https://gitlab.example.com/issues/42", false);
        when(gateway.provider()).thenReturn("gitlab");
        when(gateway.externalProjectKey(task.projectId())).thenReturn("123");
        when(repository.reserve(eq(task), eq("GITLAB"), eq("gitlab"), eq("123"), any(), eq(NOW)))
                .thenReturn(pending);
        when(gateway.createOrFind(eq(task), any())).thenReturn(reference);
        when(repository.markDelivered(task.id(), reference, NOW)).thenReturn(delivered);
        IncidentCreateApprovedToolExecutor executor = executor(repository, gateway);

        var result = executor.execute(task);

        assertThat(result.path("deliveryStatus").asText()).isEqualTo("DELIVERED");
        assertThat(result.path("externalTicketId").asText()).isEqualTo("9001");
        verify(repository).markDelivered(task.id(), reference, NOW);
    }

    /**
     * 验证审批重试期间外部项目映射发生变化时执行器失败关闭，不把旧审批授权用于新目标。
     */
    @Test
    void rejectsReservedProjectionWhenDeliveryTargetChanged() {
        IncidentTicketRepository repository = mock(IncidentTicketRepository.class);
        IncidentTicketGateway gateway = mock(IncidentTicketGateway.class);
        ApprovalTask task = task();
        IncidentTicket staleProjection = new IncidentTicket(
                UUID.randomUUID(), task.projectId(), task.id(),
                task.requestArguments().path("title").asText(),
                task.requestArguments().path("summary").asText(),
                task.requestArguments().path("service").asText(),
                "OPEN", task.requesterId(), "GITLAB", IncidentDeliveryStatus.FAILED,
                "gitlab", "old-project", null, null, null,
                "opspilot-approval-" + task.id(), "上次交付失败", null, NOW, NOW);
        when(gateway.provider()).thenReturn("gitlab");
        when(gateway.externalProjectKey(task.projectId())).thenReturn("new-project");
        when(repository.reserve(
                eq(task), eq("GITLAB"), eq("gitlab"), eq("new-project"), any(), eq(NOW)))
                .thenReturn(staleProjection);
        IncidentCreateApprovedToolExecutor executor = executor(repository, gateway);

        assertThatThrownBy(() -> executor.execute(task))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.APPROVAL_REQUEST_CHANGED))
                .hasMessageContaining("重新发起审批");
        verify(gateway, never()).createOrFind(any(), any());
        verify(repository, never()).markDelivered(any(), any(), any());
        verify(repository, never()).markFailed(any(), any(), any());
    }

    /**
     * 使用固定时钟构造测试执行器。
     */
    private IncidentCreateApprovedToolExecutor executor(
            IncidentTicketRepository repository,
            IncidentTicketGateway gateway) {
        return new IncidentCreateApprovedToolExecutor(
                repository,
                gateway,
                MAPPER,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /**
     * 构造已批准工单任务。
     */
    private ApprovalTask task() {
        ObjectNode arguments = MAPPER.createObjectNode()
                .put("title", "支付服务持续返回 502")
                .put("summary", "生产环境错误率超过阈值")
                .put("service", "payment-service");
        UUID taskId = UUID.randomUUID();
        return new ApprovalTask(
                taskId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "incident.create", "创建故障工单", arguments,
                "request-hash", "contract-hash", "incident-" + taskId,
                ApprovalStatus.APPROVED, NOW.plusSeconds(1800), UUID.randomUUID(),
                "同意", NOW, null, 0, null, null, null, NOW, NOW);
    }

    /**
     * 构造不同交付状态的本地工单投影。
     */
    private IncidentTicket ticket(
            ApprovalTask task,
            IncidentDeliveryStatus status,
            String externalId,
            String externalKey) {
        return new IncidentTicket(
                UUID.randomUUID(), task.projectId(), task.id(),
                task.requestArguments().path("title").asText(),
                task.requestArguments().path("summary").asText(),
                task.requestArguments().path("service").asText(),
                "OPEN", task.requesterId(), "GITLAB", status,
                "gitlab", "123", externalId, externalKey,
                externalId == null ? null : "https://gitlab.example.com/issues/42",
                "opspilot-approval-" + task.id(), null,
                status == IncidentDeliveryStatus.DELIVERED ? NOW : null,
                NOW, NOW);
    }
}
