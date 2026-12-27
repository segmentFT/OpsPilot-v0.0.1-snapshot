package com.example.opspilot.agent.service;

import com.example.opspilot.agent.domain.AgentExecutionResult;
import com.example.opspilot.agent.web.AgentExecuteRequest;
import com.example.opspilot.agent.web.AgentExecuteResponse;
import com.example.opspilot.agent.web.AgentStreamEvent;
import com.example.opspilot.audit.service.AuditService;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.conversation.domain.Conversation;
import com.example.opspilot.conversation.service.ConversationService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Agent SSE 流式响应服务。
 *
 * <p>当前 Agent 编排器提供完整结果，因此本服务把已经完成的高层阶段和回答文本拆成多个 SSE
 * 事件发送。这样客户端可以立即展示进度，同时仍然使用同一套同步编排逻辑保证答案和引用一致。</p>
 */
@Service
public class AgentStreamingService {

    private static final long EMITTER_TIMEOUT_MILLIS = 120_000L;
    private static final int ANSWER_CHUNK_SIZE = 200;

    private final AgentOrchestrator agentOrchestrator;
    private final ConversationService conversationService;
    private final AuditService auditService;
    private final TaskExecutor taskExecutor;
    private final SseEventStore eventStore;

    /**
     * 创建 Agent 流式响应服务。
     *
     * @param agentOrchestrator Agent 同步编排器
     * @param conversationService 会话服务
     * @param auditService 审计服务
     * @param taskExecutor 流式后台任务执行器
     * @param eventStore SSE 事件短期存储
     */
    @Autowired
    public AgentStreamingService(
            AgentOrchestrator agentOrchestrator,
            ConversationService conversationService,
            AuditService auditService,
            @Qualifier("agentStreamingTaskExecutor") TaskExecutor taskExecutor,
            SseEventStore eventStore) {
        this.agentOrchestrator = agentOrchestrator;
        this.conversationService = conversationService;
        this.auditService = auditService;
        this.taskExecutor = taskExecutor;
        this.eventStore = eventStore;
    }

    /**
     * 创建使用内存事件存储的流式服务，兼容不加载 Spring 容器的单元测试。
     *
     * @param agentOrchestrator Agent 编排器
     * @param conversationService 会话服务
     * @param auditService 审计服务
     * @param taskExecutor 后台任务执行器
     */
    public AgentStreamingService(
            AgentOrchestrator agentOrchestrator,
            ConversationService conversationService,
            AuditService auditService,
            TaskExecutor taskExecutor) {
        this(agentOrchestrator, conversationService, auditService, taskExecutor,
                new InMemorySseEventStore());
    }

    /**
     * 创建一次 Agent 流式响应。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param request Agent 问题和可选会话标识
     * @return 已发送 started 事件的 SSE 发射器
     */
    public SseEmitter stream(
            Authentication authentication,
            UUID projectId,
            AgentExecuteRequest request) {
        Conversation conversation = conversationService.open(
                authentication, projectId, request.serviceId(), request.conversationId());
        conversationService.appendUserMessage(conversation, request.query());
        UUID requestId = UUID.randomUUID();
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MILLIS);
        EventSender sender = new EventSender(emitter, requestId, conversation.id(), eventStore);
        auditService.record(
                authentication,
                "AGENT_STREAM_REQUESTED",
                "CONVERSATION",
                conversation.id().toString(),
                "已提交 Agent 流式故障分析请求");
        try {
            sender.send("started", Map.of(
                    "conversationId", conversation.id(),
                    "message", "已接收问题，开始执行故障分析"));
            taskExecutor.execute(() -> executeAsync(
                    authentication, projectId, request, conversation, sender));
        } catch (RuntimeException exception) {
            sendFailure(authentication, sender, conversation, exception);
        }
        return emitter;
    }

    /**
     * 重放指定流请求在断线后尚未收到的事件。
     *
     * <p>重放接口只负责短期事件恢复，最终会话内容仍以会话消息接口为准。没有找到事件时会返回
     * 一个已结束的空流，客户端可以据此重新发起完整请求。</p>
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param requestId 原流式请求标识
     * @param afterSequence 客户端已经收到的最后序号
     * @return SSE 重放发射器
     */
    public SseEmitter replay(
            Authentication authentication,
            UUID projectId,
            UUID requestId,
            long afterSequence) {
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MILLIS);
        try {
            var events = eventStore.after(requestId, Math.max(0L, afterSequence));
            if (!events.isEmpty()) {
                conversationService.open(
                        authentication,
                        projectId,
                        null,
                        events.getFirst().conversationId());
            }
            for (AgentStreamEvent event : events) {
                emitter.send(SseEmitter.event()
                        .id(Long.toString(event.sequence()))
                        .name(event.type())
                        .data(event, MediaType.APPLICATION_JSON));
            }
            emitter.complete();
        } catch (Exception exception) {
            emitter.completeWithError(exception);
        }
        return emitter;
    }

    /**
     * 在后台线程执行编排并向客户端推送阶段事件。
     *
     * @param authentication 当前认证信息，用于记录审计操作者
     * @param projectId 项目标识
     * @param request Agent 请求
     * @param conversation 会话
     * @param sender SSE 事件发送器
     */
    private void executeAsync(
            Authentication authentication,
            UUID projectId,
            AgentExecuteRequest request,
            Conversation conversation,
            EventSender sender) {
        try {
            AgentExecutionResult result = agentOrchestrator.executeStreaming(
                    authentication,
                    projectId,
                    request.toQuery(),
                    conversation.id(),
                    chunk -> sender.send("answer", Map.of("content", chunk)));
            if (result == null) {
                // 兼容旧版测试替身或外部实现没有实现默认流式方法的情况。
                result = agentOrchestrator.execute(projectId, request.toQuery());
                sendAnswerChunks(sender, result.answer());
            }
            for (String step : result.executionSteps()) {
                sender.send("progress", Map.of("message", step));
            }
            // 模型客户端不支持真正增量输出时，编排器会在 executeStreaming 中退化为一次性回调。
            conversationService.appendAssistantMessage(conversation, result.answer());
            auditService.record(
                    authentication,
                    "AGENT_STREAM_COMPLETED",
                    "CONVERSATION",
                    conversation.id().toString(),
                    "Agent 流式故障分析已完成，状态：" + result.status());
            sender.send("completed", AgentExecuteResponse.from(result, conversation.id()));
            sender.complete();
        } catch (RuntimeException exception) {
            sendFailure(authentication, sender, conversation, exception);
        }
    }

    /**
     * 将最终回答拆分为有限长度的文本事件，避免单个 SSE 帧过大。
     *
     * @param sender SSE 事件发送器
     * @param answer 完整回答
     */
    private void sendAnswerChunks(EventSender sender, String answer) {
        if (answer == null || answer.isEmpty()) {
            return;
        }
        for (int start = 0; start < answer.length(); start += ANSWER_CHUNK_SIZE) {
            int end = Math.min(answer.length(), start + ANSWER_CHUNK_SIZE);
            sender.send("answer", Map.of("content", answer.substring(start, end)));
        }
    }

    /**
     * 将异常转换为安全错误事件并结束 SSE 连接。
     *
     * @param authentication 当前认证信息
     * @param sender SSE 事件发送器
     * @param conversation 当前会话
     * @param exception 后台执行异常
     */
    private void sendFailure(
            Authentication authentication,
            EventSender sender,
            Conversation conversation,
            RuntimeException exception) {
        String code = ErrorCode.INTERNAL_ERROR.code();
        String message = ErrorCode.INTERNAL_ERROR.message();
        if (exception instanceof BusinessException businessException) {
            code = businessException.getErrorCode().code();
            message = businessException.getMessage();
        }
        try {
            auditService.record(
                    authentication,
                    "AGENT_STREAM_FAILED",
                    "CONVERSATION",
                    conversation.id().toString(),
                    "Agent 流式故障分析失败，错误码：" + code);
        } catch (RuntimeException ignored) {
            // 审计依赖异常时仍然向客户端返回原始业务失败，避免掩盖真正原因。
        }
        try {
            sender.send("error", Map.of("code", code, "message", message));
        } finally {
            sender.completeWithError(exception);
        }
    }

    /**
     * 负责生成有序 SSE 事件并隐藏发射器细节。
     */
    private static final class EventSender {

        private final SseEmitter emitter;
        private final UUID requestId;
        private final UUID conversationId;
        private final SseEventStore eventStore;
        private long sequence;

        /**
         * 创建事件发送器。
         *
         * @param emitter Spring SSE 发射器
         * @param requestId 流式请求标识
         * @param conversationId 会话标识
         */
        private EventSender(SseEmitter emitter, UUID requestId, UUID conversationId) {
            this(emitter, requestId, conversationId, null);
        }

        /**
         * 创建带事件存储的事件发送器。
         *
         * @param emitter SSE 发射器
         * @param requestId 流式请求标识
         * @param conversationId 会话标识
         * @param eventStore 事件短期存储
         */
        private EventSender(
                SseEmitter emitter,
                UUID requestId,
                UUID conversationId,
                SseEventStore eventStore) {
            this.emitter = emitter;
            this.requestId = requestId;
            this.conversationId = conversationId;
            this.eventStore = eventStore;
        }

        /**
         * 发送一个带有统一元数据的 SSE 事件。
         *
         * @param type 事件类型
         * @param data 事件数据
         */
        private synchronized void send(String type, Object data) {
            AgentStreamEvent event = new AgentStreamEvent(
                    type,
                    requestId,
                    conversationId,
                    ++sequence,
                    data,
                    Instant.now());
            try {
                if (eventStore != null) {
                    eventStore.append(event);
                }
                emitter.send(SseEmitter.event()
                        .id(Long.toString(event.sequence()))
                        .name(type)
                        .data(event, MediaType.APPLICATION_JSON));
            } catch (Exception exception) {
                throw new IllegalStateException("SSE 事件发送失败", exception);
            }
        }

        /**
         * 正常结束 SSE 连接。
         */
        private void complete() {
            if (eventStore != null) {
                eventStore.complete(requestId);
            }
            emitter.complete();
        }

        /**
         * 以异常结束 SSE 连接。
         *
         * @param exception 后台执行异常
         */
        private void completeWithError(Throwable exception) {
            if (eventStore != null) {
                eventStore.complete(requestId);
            }
            emitter.completeWithError(exception);
        }
    }
}
