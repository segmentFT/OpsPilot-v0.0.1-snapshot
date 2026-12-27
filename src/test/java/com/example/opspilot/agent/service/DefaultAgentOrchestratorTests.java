package com.example.opspilot.agent.service;

import com.example.opspilot.agent.config.AgentProperties;
import com.example.opspilot.agent.domain.AgentChatRequest;
import com.example.opspilot.agent.domain.AgentExecutionResult;
import com.example.opspilot.agent.domain.AgentExecutionStatus;
import com.example.opspilot.agent.domain.AgentPrompt;
import com.example.opspilot.agent.domain.AgentQuery;
import com.example.opspilot.agent.domain.AgentSource;
import com.example.opspilot.agent.domain.AgentToolCall;
import com.example.opspilot.agent.domain.AgentToolSpec;
import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.approval.service.ApprovalTaskService;
import com.example.opspilot.tool.ToolOperationType;
import com.example.opspilot.tool.domain.ToolDefinition;
import com.example.opspilot.tool.domain.ToolRiskLevel;
import com.example.opspilot.tool.service.ToolRegistryService;
import com.example.opspilot.common.error.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.core.Authentication;
import com.example.opspilot.knowledge.service.KnowledgeSearchService;
import com.example.opspilot.knowledge.web.KnowledgeSearchHitResponse;
import com.example.opspilot.knowledge.web.KnowledgeSearchResponse;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

/**
 * Agent 编排器测试。
 */
class DefaultAgentOrchestratorTests {

    /**
     * 验证编排器会先使用知识库结果，再把回答和证据组合成最终结果。
     */
    @Test
    void executesRetrievalAndModelGeneration() {
        KnowledgeSearchService searchService = mock(KnowledgeSearchService.class);
        AgentPromptBuilder promptBuilder = mock(AgentPromptBuilder.class);
        AgentChatService chatService = mock(AgentChatService.class);
        AgentProperties properties = properties();
        UUID projectId = UUID.randomUUID();
        UUID chunkId = UUID.randomUUID();
        KnowledgeSearchHitResponse hit = new KnowledgeSearchHitResponse(
                chunkId,
                UUID.randomUUID(),
                null,
                "runbook.md",
                "text/markdown",
                0,
                "检查网关超时。",
                0.9D,
                "runbook.md（第1段）");
        when(searchService.search(any(), any())).thenReturn(new KnowledgeSearchResponse(
                "服务出现 502",
                5,
                0.7D,
                List.of(hit)));
        AgentPrompt prompt = new AgentPrompt("服务出现 502", List.of(), "system", "user");
        when(promptBuilder.build(any(), any())).thenReturn(prompt);
        when(chatService.complete(prompt)).thenReturn(new AgentChatResult("检查网关。", "test-model", false));

        DefaultAgentOrchestrator orchestrator = new DefaultAgentOrchestrator(
                searchService, promptBuilder, chatService, properties);
        AgentExecutionResult result = orchestrator.execute(
                projectId,
                new AgentQuery("服务出现 502", null, 5, 0.7D));

        assertThat(result.status()).isEqualTo(AgentExecutionStatus.COMPLETED);
        assertThat(result.answer()).isEqualTo("检查网关。");
        assertThat(result.sources()).singleElement().extracting(AgentSource::chunkId).isEqualTo(chunkId);
        assertThat(result.executionSteps()).hasSize(3);
    }

    /**
     * 验证模型工具请求会被执行，并将工具结果作为下一轮模型消息继续生成最终回答。
     */
    @Test
    void executesToolCallAndContinuesWithToolResult() throws Exception {
        KnowledgeSearchService searchService = mock(KnowledgeSearchService.class);
        AgentPromptBuilder promptBuilder = mock(AgentPromptBuilder.class);
        AgentChatService chatService = mock(AgentChatService.class);
        ToolRegistryService registry = mock(ToolRegistryService.class);
        AgentToolExecutionService executionService = mock(AgentToolExecutionService.class);
        Authentication authentication = mock(Authentication.class);
        UUID projectId = UUID.randomUUID();
        KnowledgeSearchHitResponse hit = new KnowledgeSearchHitResponse(
                UUID.randomUUID(), UUID.randomUUID(), null, "runbook.md", "text/markdown", 0,
                "检查网关超时。", 0.9D, "runbook.md（第1段）");
        when(searchService.search(any(), any())).thenReturn(new KnowledgeSearchResponse(
                "服务出现 502", 5, 0.7D, List.of(hit)));
        AgentPrompt prompt = new AgentPrompt("服务出现 502", List.of(), "system", "user");
        when(promptBuilder.build(any(), any())).thenReturn(prompt);
        ToolDefinition definition = new ToolDefinition(
                UUID.randomUUID(), "log.search", "查询错误日志", "查询错误日志",
                "{\"type\":\"object\"}", ToolOperationType.READ_ONLY,
                com.example.opspilot.auth.domain.PermissionCode.TOOL_READ_EXECUTE,
                ToolRiskLevel.LOW, 5000, true, java.time.Instant.now(), java.time.Instant.now());
        when(registry.listEnabled()).thenReturn(List.of(definition));
        AgentToolCall call = new AgentToolCall(
                "call-1", "log.search", new ObjectMapper().readTree("{\"service\":\"payment\",\"keyword\":\"502\"}"));
        when(chatService.complete(any(com.example.opspilot.agent.domain.AgentChatRequest.class)))
                .thenReturn(new AgentChatResult("", "test-model", false, null, null, null, List.of(call)))
                .thenReturn(new AgentChatResult("根据日志结果，当前没有实时日志数据。", "test-model", false));
        when(executionService.execute(any(), any(), any(), any()))
                .thenReturn(new AgentToolExecutionService.AgentToolResult(
                        "call-1", "log.search", new ObjectMapper().readTree("{\"status\":\"NO_LIVE_DATA\"}"), true));

        DefaultAgentOrchestrator orchestrator = new DefaultAgentOrchestrator(
                searchService, promptBuilder, chatService, properties(),
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry(),
                registry, executionService, new ObjectMapper());

        AgentExecutionResult result = orchestrator.execute(
                authentication, projectId,
                new AgentQuery("服务出现 502", null, 5, 0.7D), UUID.randomUUID());

        assertThat(result.answer()).contains("没有实时日志");
        assertThat(result.executionSteps()).anyMatch(step -> step.contains("log.search"));
        verify(executionService).execute(any(), any(), any(), any());
    }

    /**
     * 验证当前用户存在已批准写任务时，工具目录会明确告诉模型该工具可以按审批参数执行。
     *
     * <p>写工具在审批前也需要出现在目录中，以便 Agent 能够发起审批；本测试关注审批通过后
     * 目录描述发生的状态变化，而不是简单地依赖工具是否启用。</p>
     */
    @Test
    void exposesApprovedWriteToolStateToModel() {
        KnowledgeSearchService searchService = mock(KnowledgeSearchService.class);
        AgentPromptBuilder promptBuilder = mock(AgentPromptBuilder.class);
        AgentChatService chatService = mock(AgentChatService.class);
        ToolRegistryService registry = mock(ToolRegistryService.class);
        AgentToolExecutionService executionService = mock(AgentToolExecutionService.class);
        ApprovalTaskService approvalTaskService = mock(ApprovalTaskService.class);
        Authentication authentication = mock(Authentication.class);
        UUID projectId = UUID.randomUUID();
        AtomicReference<AgentChatRequest> capturedRequest = new AtomicReference<>();

        ToolDefinition definition = new ToolDefinition(
                UUID.randomUUID(),
                "incident.create",
                "创建故障工单",
                "创建故障工单",
                "{\"type\":\"object\"}",
                ToolOperationType.WRITE_REQUIRES_APPROVAL,
                com.example.opspilot.auth.domain.PermissionCode.TOOL_WRITE_REQUEST,
                ToolRiskLevel.HIGH,
                5000,
                true,
                java.time.Instant.now(),
                java.time.Instant.now());
        ApprovalTask approvedTask = mock(ApprovalTask.class);
        when(approvedTask.toolName()).thenReturn("incident.create");
        when(registry.listEnabled()).thenReturn(List.of(definition));
        when(approvalTaskService.findAgentVisibleApprovedTasks(authentication, projectId))
                .thenReturn(List.of(approvedTask));
        when(searchService.search(any(), any())).thenReturn(new KnowledgeSearchResponse(
                "创建工单", 5, 0.7D, List.of()));
        AgentPrompt prompt = new AgentPrompt("创建工单", List.of(), "system", "user");
        when(promptBuilder.build(any(), any())).thenReturn(prompt);
        when(chatService.complete(any(AgentChatRequest.class))).thenAnswer(invocation -> {
            capturedRequest.set(invocation.getArgument(0));
            return new AgentChatResult("请确认工单状态。", "test-model", false);
        });

        DefaultAgentOrchestrator orchestrator = new DefaultAgentOrchestrator(
                searchService,
                promptBuilder,
                chatService,
                properties(),
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry(),
                registry,
                executionService,
                approvalTaskService,
                new ObjectMapper());

        orchestrator.execute(
                authentication,
                projectId,
                new AgentQuery("创建工单", null, 5, 0.7D),
                UUID.randomUUID());

        assertThat(capturedRequest.get()).isNotNull();
        assertThat(capturedRequest.get().tools())
                .singleElement()
                .extracting(AgentToolSpec::description)
                .asString()
                .contains("审批通过的固定参数任务");
    }

    /**
     * 构造测试用 Agent 配置。
     *
     * @return 测试配置
     */
    private AgentProperties properties() {
        return new AgentProperties(
                true,
                "local",
                "",
                "",
                "test-model",
                0.2D,
                512,
                Duration.ofSeconds(5),
                true,
                1000,
                2000);
    }
}
