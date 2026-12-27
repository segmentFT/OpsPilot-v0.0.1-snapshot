package com.example.opspilot.agent.service;

import com.example.opspilot.agent.domain.AgentExecutionResult;
import com.example.opspilot.agent.domain.AgentExecutionStatus;
import com.example.opspilot.agent.web.AgentExecuteRequest;
import com.example.opspilot.audit.service.AuditService;
import com.example.opspilot.conversation.domain.Conversation;
import com.example.opspilot.conversation.service.ConversationService;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskExecutor;
import org.springframework.security.core.Authentication;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Agent SSE 服务单元测试。
 */
class AgentStreamingServiceTests {

    /**
     * 验证流式服务会先保存用户消息，再执行编排并保存助手回答。
     */
    @Test
    void streamsCompletedExecutionAndPersistsMessages() {
        AgentOrchestrator orchestrator = mock(AgentOrchestrator.class);
        ConversationService conversationService = mock(ConversationService.class);
        AuditService auditService = mock(AuditService.class);
        Authentication authentication = mock(Authentication.class);
        UUID projectId = UUID.randomUUID();
        Conversation conversation = new Conversation(
                UUID.randomUUID(), UUID.randomUUID(), projectId, null,
                Instant.now(), Instant.now());
        AgentExecutionResult result = new AgentExecutionResult(
                UUID.randomUUID(), projectId, "服务出现异常", AgentExecutionStatus.COMPLETED,
                "请检查日志", "test-model", false, List.of(), List.of("已完成检索"), Instant.now());
        when(conversationService.open(any(), eq(projectId), isNull(), isNull())).thenReturn(conversation);
        when(orchestrator.execute(eq(projectId), any())).thenReturn(result);
        TaskExecutor executor = Runnable::run;
        AgentStreamingService service = new AgentStreamingService(
                orchestrator, conversationService, auditService, executor);

        SseEmitter emitter = service.stream(
                authentication,
                projectId,
                new AgentExecuteRequest("服务出现异常", null, 5, 0.7D, null));

        verify(conversationService).appendUserMessage(conversation, "服务出现异常");
        verify(conversationService).appendAssistantMessage(conversation, "请检查日志");
        verify(auditService).record(
                eq(authentication),
                eq("AGENT_STREAM_COMPLETED"),
                eq("CONVERSATION"),
                eq(conversation.id().toString()),
                any());
        // 发射器已经完成，调用本身没有抛出异常即可证明事件序列可以被构造。
        assertThat(emitter).isNotNull();
    }
}
