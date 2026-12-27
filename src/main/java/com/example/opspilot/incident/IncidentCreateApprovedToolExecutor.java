package com.example.opspilot.incident;

import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.approval.execution.ApprovedToolExecutor;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.incident.domain.IncidentDeliveryStatus;
import com.example.opspilot.incident.domain.IncidentTicket;
import com.example.opspilot.incident.integration.IncidentDeliveryException;
import com.example.opspilot.incident.integration.IncidentTicketGateway;
import com.example.opspilot.incident.integration.IncidentTicketReference;
import com.example.opspilot.incident.repository.IncidentTicketRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * {@code incident.create} 工具的获批执行器。
 *
 * <p>执行器先按审批任务标识预留本地工单投影，再通过当前配置的交付网关创建外部工单。
 * GitLab 与 MCP 外部网关都会使用稳定来源键，并在重试时先查询既有工单，因此即使外部
 * 创建成功后响应丢失，也能恢复原工单而不会重复创建。</p>
 */
@Component
public class IncidentCreateApprovedToolExecutor implements ApprovedToolExecutor {

    private static final String TOOL_NAME = "incident.create";

    private final IncidentTicketRepository repository;
    private final IncidentTicketGateway gateway;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /**
     * 创建故障工单获批执行器。
     *
     * @param repository 本地工单投影仓储
     * @param gateway 本地或外部工单交付网关
     * @param objectMapper 工具执行结果 JSON 构造器
     */
    @Autowired
    public IncidentCreateApprovedToolExecutor(
            IncidentTicketRepository repository,
            IncidentTicketGateway gateway,
            ObjectMapper objectMapper) {
        this(repository, gateway, objectMapper, Clock.systemUTC());
    }

    /**
     * 创建可注入时钟的故障工单执行器，供确定性测试复用。
     *
     * @param repository 本地工单投影仓储
     * @param gateway 本地或外部工单交付网关
     * @param objectMapper 工具执行结果 JSON 构造器
     * @param clock 业务时间源
     */
    IncidentCreateApprovedToolExecutor(
            IncidentTicketRepository repository,
            IncidentTicketGateway gateway,
            ObjectMapper objectMapper,
            Clock clock) {
        this.repository = repository;
        this.gateway = gateway;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * 返回该执行器对应的稳定工具名称。
     *
     * @return {@code incident.create}
     */
    @Override
    public String toolName() {
        return TOOL_NAME;
    }

    /**
     * 使用已经审批的标题、摘要和服务名称幂等创建本地或外部故障工单。
     *
     * @param task 已通过审批并领取执行租约的任务
     * @return 包含工单标识和状态的安全结果
     */
    @Override
    public JsonNode execute(ApprovalTask task) {
        Instant now = clock.instant();
        String sourceKey = sourceKey(task);
        String provider = gateway.provider();
        String deliveryMode = provider.toUpperCase(java.util.Locale.ROOT);
        String externalProject;
        try {
            externalProject = gateway.externalProjectKey(task.projectId());
        } catch (IncidentDeliveryException exception) {
            throw new BusinessException(ErrorCode.APPROVAL_EXECUTION_FAILED, exception.getMessage());
        }
        IncidentTicket reserved = repository.reserve(
                task,
                deliveryMode,
                provider,
                externalProject,
                sourceKey,
                now);
        verifyReservedProjection(
                reserved,
                task,
                deliveryMode,
                provider,
                externalProject,
                sourceKey);
        if (reserved.deliveryStatus() == IncidentDeliveryStatus.DELIVERED) {
            return toResult(reserved, true);
        }
        try {
            IncidentTicketReference reference = gateway.createOrFind(task, sourceKey);
            IncidentTicket delivered = repository.markDelivered(task.id(), reference, clock.instant());
            return toResult(delivered, reference.reused());
        } catch (IncidentDeliveryException exception) {
            repository.markFailed(task.id(), exception.getMessage(), clock.instant());
            throw new BusinessException(ErrorCode.APPROVAL_EXECUTION_FAILED, exception.getMessage());
        }
    }

    /**
     * 构造跨节点、跨重试保持不变的外部来源键。
     *
     * @param task 来源审批任务
     * @return 可以安全写入外部工单描述的稳定标记
     */
    private String sourceKey(ApprovalTask task) {
        return "opspilot-approval-" + task.id();
    }

    /**
     * 复核数据库中已经存在的工单投影仍然对应当前审批任务和原交付目标。
     *
     * <p>{@code reserve} 使用审批任务标识做幂等键，因此重试时可能读取早先版本创建的记录。
     * 如果运维人员在两次执行之间修改了 GitLab/MCP 模式、项目映射或提供方配置，继续使用
     * 当前网关会把同一个审批授权扩大到另一个外部目标。这里在任何外部调用前进行失败关闭，
     * 要求调用方重新发起审批，让审批人明确确认新的交付目标。</p>
     *
     * @param reserved 数据库中创建或读取到的本地投影
     * @param task 当前已批准且参数不可变的审批任务
     * @param expectedDeliveryMode 当前网关对应的交付模式
     * @param expectedProvider 当前网关稳定提供方名称
     * @param expectedExternalProject 当前配置映射的外部项目
     * @param expectedSourceKey 当前审批任务派生的稳定来源键
     * @throws BusinessException 投影身份、业务参数或外部目标与当前审批不一致时抛出
     */
    private void verifyReservedProjection(
            IncidentTicket reserved,
            ApprovalTask task,
            String expectedDeliveryMode,
            String expectedProvider,
            String expectedExternalProject,
            String expectedSourceKey) {
        JsonNode arguments = task.requestArguments();
        boolean matches = reserved != null
                && Objects.equals(reserved.sourceApprovalTaskId(), task.id())
                && Objects.equals(reserved.projectId(), task.projectId())
                && Objects.equals(reserved.createdBy(), task.requesterId())
                && Objects.equals(reserved.title(), arguments.path("title").asText())
                && Objects.equals(reserved.summary(), arguments.path("summary").asText())
                && Objects.equals(reserved.serviceName(), arguments.path("service").asText())
                && Objects.equals(reserved.deliveryMode(), expectedDeliveryMode)
                && Objects.equals(reserved.externalSystem(), expectedProvider)
                && Objects.equals(reserved.externalProjectKey(), expectedExternalProject)
                && Objects.equals(reserved.externalSourceKey(), expectedSourceKey);
        if (!matches) {
            throw new BusinessException(
                    ErrorCode.APPROVAL_REQUEST_CHANGED,
                    "工单交付目标或本地投影已发生变化，请重新发起审批");
        }
    }

    /**
     * 将本地投影压缩为审批执行结果，只返回后续定位工单所需的有限字段。
     *
     * @param ticket 已确认交付的本地投影
     * @param reused 当前执行是否通过来源键恢复了既有工单
     * @return 保存进审批任务的结构化结果
     */
    private JsonNode toResult(IncidentTicket ticket, boolean reused) {
        return objectMapper.createObjectNode()
                .put("incidentId", ticket.id().toString())
                .put("status", ticket.status())
                .put("deliveryStatus", ticket.deliveryStatus().name())
                .put("externalSystem", ticket.externalSystem())
                .put("externalProject", ticket.externalProjectKey())
                .put("externalTicketId", ticket.externalTicketId())
                .put("externalTicketKey", ticket.externalTicketKey())
                .put("externalTicketUrl", ticket.externalTicketUrl())
                .put("reused", reused);
    }
}
