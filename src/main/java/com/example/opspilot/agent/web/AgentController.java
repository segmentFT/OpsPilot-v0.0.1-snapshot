package com.example.opspilot.agent.web;

import com.example.opspilot.agent.service.AgentOrchestrator;
import com.example.opspilot.agent.service.AgentStreamingService;
import com.example.opspilot.audit.service.AuditService;
import com.example.opspilot.common.web.ApiResponse;
import com.example.opspilot.conversation.domain.Conversation;
import com.example.opspilot.conversation.service.ConversationService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.UUID;

/**
 * 提供项目范围内的 Agent 故障分析接口。
 *
 * <p>接口只允许具有项目读取权限的用户调用。Agent 可以直接调用已注册的只读工具；需要改变外部
 * 状态的工具首次调用只创建审批任务，审批通过后使用相同参数再次调用时才会进入获批执行流程。</p>
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/agent")
public class AgentController {

    private final AgentOrchestrator agentOrchestrator;
    private final AgentStreamingService agentStreamingService;
    private final ConversationService conversationService;
    private final AuditService auditService;

    /**
     * 创建 Agent 控制器。
     *
     * @param agentOrchestrator Agent 编排服务
     * @param agentStreamingService Agent SSE 流式服务
     * @param conversationService 会话服务
     * @param auditService 审计服务
     */
    public AgentController(
            AgentOrchestrator agentOrchestrator,
            AgentStreamingService agentStreamingService,
            ConversationService conversationService,
            AuditService auditService) {
        this.agentOrchestrator = agentOrchestrator;
        this.agentStreamingService = agentStreamingService;
        this.conversationService = conversationService;
        this.auditService = auditService;
    }

    /**
     * 执行一次项目范围内的故障分析。
     *
     * @param projectId 项目唯一标识
     * @param request 故障问题和可选检索参数
     * @return 包含回答、引用和高层执行步骤的统一响应
     */
    @PostMapping("/execute")
    @PreAuthorize("@projectAuthorization.canRead(authentication, #projectId)")
    public ApiResponse<AgentExecuteResponse> execute(
            Authentication authentication,
            @PathVariable UUID projectId,
            @Valid @RequestBody AgentExecuteRequest request) {
        Conversation conversation = conversationService.open(
                authentication, projectId, request.serviceId(), request.conversationId());
        conversationService.appendUserMessage(conversation, request.query());
        auditService.record(
                authentication,
                projectId,
                "AGENT_EXECUTE_REQUESTED",
                "CONVERSATION",
                conversation.id().toString(),
                "已提交 Agent 故障分析请求");
        try {
            var result = agentOrchestrator.execute(
                    authentication,
                    projectId,
                    request.toQuery(),
                    conversation.id());
            conversationService.appendAssistantMessage(conversation, result.answer());
            auditService.record(
                    authentication,
                    projectId,
                    "AGENT_EXECUTE_COMPLETED",
                    "CONVERSATION",
                    conversation.id().toString(),
                    "Agent 故障分析已完成，状态：" + result.status());
            return ApiResponse.success(AgentExecuteResponse.from(result, conversation.id()));
        } catch (RuntimeException exception) {
            auditService.record(
                    authentication,
                    projectId,
                    "AGENT_EXECUTE_FAILED",
                    "CONVERSATION",
                    conversation.id().toString(),
                    "Agent 故障分析失败");
            throw exception;
        }
    }

    /**
     * 以 Server-Sent Events 形式执行一次项目范围内的故障分析。
     *
     * <p>事件流会先发送 started，再发送高层 progress 和 answer 片段，最后发送 completed。
     * 客户端断开或后台失败时会发送 error 事件并结束连接。</p>
     *
     * @param authentication 当前认证信息
     * @param projectId 项目唯一标识
     * @param request 故障问题和可选会话标识
     * @return SSE 响应发射器
     */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("@projectAuthorization.canRead(authentication, #projectId)")
    public org.springframework.web.servlet.mvc.method.annotation.SseEmitter stream(
            Authentication authentication,
            @PathVariable UUID projectId,
            @Valid @RequestBody AgentExecuteRequest request) {
        return agentStreamingService.stream(authentication, projectId, request);
    }

    /**
     * 重放断线后尚未接收的 SSE 事件。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param requestId 原流式请求标识
     * @param afterSequence 客户端已收到的最后序号
     * @return SSE 重放发射器
     */
    @PostMapping(value = "/stream/{requestId}/replay", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("@projectAuthorization.canRead(authentication, #projectId)")
    public org.springframework.web.servlet.mvc.method.annotation.SseEmitter replay(
            Authentication authentication,
            @PathVariable UUID projectId,
            @PathVariable UUID requestId,
            @RequestParam(defaultValue = "0") long afterSequence) {
        return agentStreamingService.replay(authentication, projectId, requestId, afterSequence);
    }
}
