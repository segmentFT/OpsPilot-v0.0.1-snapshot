package com.example.opspilot.agent.service;

import com.example.opspilot.agent.config.AgentProperties;
import com.example.opspilot.agent.domain.AgentChatRequest;
import com.example.opspilot.agent.domain.AgentExecutionResult;
import com.example.opspilot.agent.domain.AgentExecutionStatus;
import com.example.opspilot.agent.domain.AgentMessage;
import com.example.opspilot.agent.domain.AgentPrompt;
import com.example.opspilot.agent.domain.AgentQuery;
import com.example.opspilot.agent.domain.AgentSource;
import com.example.opspilot.agent.domain.AgentToolCall;
import com.example.opspilot.agent.domain.AgentToolSpec;
import com.example.opspilot.approval.domain.ApprovalTask;
import com.example.opspilot.approval.service.ApprovalTaskService;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.example.opspilot.knowledge.service.KnowledgeSearchService;
import com.example.opspilot.knowledge.web.KnowledgeSearchRequest;
import com.example.opspilot.knowledge.web.KnowledgeSearchResponse;
import com.example.opspilot.tool.ToolOperationType;
import com.example.opspilot.tool.domain.ToolDefinition;
import com.example.opspilot.tool.service.ToolRegistryService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * OpsPilot 默认智能体编排器。
 *
 * <p>编排流程依次包含知识库检索、提示词构建、工具目录注入、模型调用、工具执行和工具结果回传。
 * 写操作工具在没有匹配审批任务时只创建审批任务；存在当前用户的已批准任务时，工具目录会明确
 * 标注该工具可按审批参数执行，后续调用由审批执行服务负责幂等落地。</p>
 */
@Service
public class DefaultAgentOrchestrator implements AgentOrchestrator {

    private final KnowledgeSearchService knowledgeSearchService;
    private final AgentPromptBuilder promptBuilder;
    private final AgentChatService chatService;
    private final AgentProperties properties;
    private final OpsPilotTelemetry telemetry;
    private final ToolRegistryService toolRegistryService;
    private final AgentToolExecutionService toolExecutionService;
    private final ApprovalTaskService approvalTaskService;
    private final ObjectMapper objectMapper;

    /**
     * 使用全部生产依赖创建智能体编排器。
     *
     * <p>该构造方法由 Spring 依赖注入使用。工具注册中心和工具执行服务均可用时，编排器会启用
     * 多轮工具调用；指标注册表用于记录成功完成的请求数量、耗时、证据数和令牌用量。</p>
     *
     * @param knowledgeSearchService 在指定项目范围内检索知识库证据的服务
     * @param promptBuilder 根据用户问题和检索证据构建模型提示词的组件
     * @param chatService 执行非流式或流式模型对话的服务
     * @param properties 智能体问题长度、工具轮数和模型行为等配置
     * @param telemetry 统一记录 Agent 指标和 OpenTelemetry 业务跨度的组件
     * @param toolRegistryService 提供当前已启用工具定义的注册中心
     * @param toolExecutionService 校验权限并执行模型工具调用的服务
     * @param approvalTaskService 查询当前用户已批准写工具任务的服务
     * @param objectMapper 解析工具输入参数模式的 JSON 映射器
     */
    @Autowired
    public DefaultAgentOrchestrator(
            KnowledgeSearchService knowledgeSearchService,
            AgentPromptBuilder promptBuilder,
            AgentChatService chatService,
            AgentProperties properties,
            OpsPilotTelemetry telemetry,
            ToolRegistryService toolRegistryService,
            AgentToolExecutionService toolExecutionService,
            ApprovalTaskService approvalTaskService,
            ObjectMapper objectMapper) {
        this.knowledgeSearchService = knowledgeSearchService;
        this.promptBuilder = promptBuilder;
        this.chatService = chatService;
        this.properties = properties;
        this.telemetry = telemetry;
        this.toolRegistryService = toolRegistryService;
        this.toolExecutionService = toolExecutionService;
        this.approvalTaskService = approvalTaskService;
        this.objectMapper = objectMapper;
    }

    /**
     * 使用指定指标注册表和完整工具依赖创建编排器。
     *
     * <p>该重载兼容已有单元测试，使测试可以直接检查内存指标；生产环境仍由 Spring 注入
     * 包含 Prometheus 和 OpenTelemetry 能力的 {@link OpsPilotTelemetry}。</p>
     *
     * @param knowledgeSearchService 知识库检索服务
     * @param promptBuilder 提示词构建器
     * @param chatService 模型客户端
     * @param properties Agent 配置
     * @param meterRegistry 测试指标注册表
     * @param toolRegistryService 工具注册中心
     * @param toolExecutionService 工具执行服务
     * @param approvalTaskService 审批任务查询服务
     * @param objectMapper JSON 映射器
     */
    public DefaultAgentOrchestrator(
            KnowledgeSearchService knowledgeSearchService,
            AgentPromptBuilder promptBuilder,
            AgentChatService chatService,
            AgentProperties properties,
            MeterRegistry meterRegistry,
            ToolRegistryService toolRegistryService,
            AgentToolExecutionService toolExecutionService,
            ApprovalTaskService approvalTaskService,
            ObjectMapper objectMapper) {
        this(
                knowledgeSearchService,
                promptBuilder,
                chatService,
                properties,
                OpsPilotTelemetry.forTests(meterRegistry),
                toolRegistryService,
                toolExecutionService,
                approvalTaskService,
                objectMapper);
    }

    /**
     * 使用工具依赖创建编排器的兼容构造方法。
     *
     * <p>保留该重载是为了兼容已有的单元测试和嵌入式调用方。未提供审批查询服务时，编排器
     * 仍然可以运行原有工具循环，但不会在工具描述中标注当前用户的审批授权状态。</p>
     *
     * @param knowledgeSearchService 知识库检索服务
     * @param promptBuilder 提示词构建器
     * @param chatService 模型客户端
     * @param properties Agent 配置
     * @param meterRegistry 指标注册表
     * @param toolRegistryService 工具注册中心
     * @param toolExecutionService 工具执行服务
     * @param objectMapper JSON 映射器
     */
    public DefaultAgentOrchestrator(
            KnowledgeSearchService knowledgeSearchService,
            AgentPromptBuilder promptBuilder,
            AgentChatService chatService,
            AgentProperties properties,
            MeterRegistry meterRegistry,
            ToolRegistryService toolRegistryService,
            AgentToolExecutionService toolExecutionService,
            ObjectMapper objectMapper) {
        this(
                knowledgeSearchService,
                promptBuilder,
                chatService,
                properties,
                OpsPilotTelemetry.forTests(meterRegistry),
                toolRegistryService,
                toolExecutionService,
                null,
                objectMapper);
    }

    /**
     * 使用核心依赖创建不启用工具调用的智能体编排器。
     *
     * <p>该构造方法用于兼容原有单元测试和嵌入式调用。它会创建独立的简单指标注册表和默认
     * JSON 映射器，并将工具相关依赖设为空，因此保留原始的单轮模型调用行为。</p>
     *
     * @param knowledgeSearchService 在指定项目范围内检索知识库证据的服务
     * @param promptBuilder 根据用户问题和检索证据构建模型提示词的组件
     * @param chatService 执行模型对话的服务
     * @param properties 智能体问题长度、工具轮数和模型行为等配置
     */
    public DefaultAgentOrchestrator(
            KnowledgeSearchService knowledgeSearchService,
            AgentPromptBuilder promptBuilder,
            AgentChatService chatService,
            AgentProperties properties) {
        this(knowledgeSearchService, promptBuilder, chatService, properties,
                OpsPilotTelemetry.noOp(), null, null, null, new ObjectMapper());
    }

    /**
     * 使用核心依赖和指定指标注册表创建不启用工具调用的智能体编排器。
     *
     * <p>该构造方法兼容已有的指标测试和嵌入式调用方式。调用方可以观察编排指标，但由于没有
     * 提供工具注册中心和执行服务，模型不会收到工具目录，也不会进入多轮工具调用流程。</p>
     *
     * @param knowledgeSearchService 在指定项目范围内检索知识库证据的服务
     * @param promptBuilder 根据用户问题和检索证据构建模型提示词的组件
     * @param chatService 执行模型对话的服务
     * @param properties 智能体问题长度、工具轮数和模型行为等配置
     * @param meterRegistry 记录本次编排执行指标的注册表
     */
    public DefaultAgentOrchestrator(
            KnowledgeSearchService knowledgeSearchService,
            AgentPromptBuilder promptBuilder,
            AgentChatService chatService,
            AgentProperties properties,
            MeterRegistry meterRegistry) {
        this(knowledgeSearchService, promptBuilder, chatService, properties,
                OpsPilotTelemetry.forTests(meterRegistry), null, null, null, new ObjectMapper());
    }

    /**
     * 在项目范围内执行一次不带用户认证和会话上下文的故障分析。
     *
     * <p>该入口适用于无需工具权限或审批归属信息的调用场景，内部仍会完成参数校验、知识库检索、
     * 提示词构建、模型调用、结果组装和指标记录。</p>
     *
     * @param projectId 限定知识库检索和执行结果归属范围的项目标识
     * @param query 用户问题及知识库检索参数
     * @return 包含最终回答、引用证据、执行状态和高层步骤的执行结果
     * @throws BusinessException 请求无效、模型响应无效或下游编排步骤失败时抛出
     */
    @Override
    public AgentExecutionResult execute(UUID projectId, AgentQuery query) {
        return executeInternal(null, projectId, query, null, null);
    }

    /**
     * 在项目范围内执行一次带用户认证上下文的故障分析。
     *
     * <p>认证信息会原样传递给工具执行服务，用于工具权限检查以及审批任务的用户归属；
     * 该入口没有会话标识，因此产生的工具调用不会关联到特定对话。</p>
     *
     * @param authentication 当前请求的用户认证信息，可以为空
     * @param projectId 限定知识库检索和工具执行范围的项目标识
     * @param query 用户问题及知识库检索参数
     * @return 包含最终回答、引用证据、执行状态和高层步骤的执行结果
     * @throws BusinessException 请求无效、模型响应无效、工具执行失败或其他编排步骤失败时抛出
     */
    @Override
    public AgentExecutionResult execute(
            Authentication authentication,
            UUID projectId,
            AgentQuery query) {
        return executeInternal(authentication, projectId, query, null, null);
    }

    /**
     * 在项目和会话范围内执行一次带用户认证上下文的故障分析。
     *
     * <p>会话标识与认证信息会传递到每一次工具执行，便于审计记录、审批任务和工具结果关联到
     * 正确的用户对话。回答仍以非流式方式一次性返回。</p>
     *
     * @param authentication 当前请求的用户认证信息，可以为空
     * @param projectId 限定知识库检索和工具执行范围的项目标识
     * @param query 用户问题及知识库检索参数
     * @param conversationId 当前对话的唯一标识，可以为空
     * @return 包含最终回答、引用证据、执行状态和高层步骤的执行结果
     * @throws BusinessException 请求无效、模型响应无效、工具执行失败或其他编排步骤失败时抛出
     */
    @Override
    public AgentExecutionResult execute(
            Authentication authentication,
            UUID projectId,
            AgentQuery query,
            UUID conversationId) {
        return executeInternal(authentication, projectId, query, conversationId, null);
    }

    /**
     * 在项目和会话范围内执行流式故障分析。
     *
     * <p>模型尚在请求工具时产生的文本片段会暂存，而不会立即发送给调用方；只有模型返回不再包含
     * 工具调用的最终回答时，暂存片段才会按顺序触发回调。这样可以避免把中间推理阶段的临时文本
     * 混入用户最终看到的回答。</p>
     *
     * @param authentication 当前请求的用户认证信息，可以为空
     * @param projectId 限定知识库检索和工具执行范围的项目标识
     * @param query 用户问题及知识库检索参数
     * @param conversationId 当前对话的唯一标识，可以为空
     * @param onDelta 按生成顺序接收最终回答文本片段的回调函数
     * @return 汇总完整回答、引用证据、执行状态和高层步骤后的执行结果
     * @throws BusinessException 请求无效、模型响应无效、工具执行失败或其他编排步骤失败时抛出
     */
    @Override
    public AgentExecutionResult executeStreaming(
            Authentication authentication,
            UUID projectId,
            AgentQuery query,
            UUID conversationId,
            Consumer<String> onDelta) {
        return executeInternal(authentication, projectId, query, conversationId, onDelta);
    }

    /**
     * 在项目范围内执行不带认证和会话上下文的流式故障分析。
     *
     * <p>该入口适用于不需要用户级工具授权的调用场景。回调接收最终回答的增量文本，方法返回值则
     * 保留完整回答和全部结构化执行信息。</p>
     *
     * @param projectId 限定知识库检索和执行结果归属范围的项目标识
     * @param query 用户问题及知识库检索参数
     * @param onDelta 按生成顺序接收最终回答文本片段的回调函数
     * @return 汇总完整回答、引用证据、执行状态和高层步骤后的执行结果
     * @throws BusinessException 请求无效、模型响应无效或其他编排步骤失败时抛出
     */
    @Override
    public AgentExecutionResult executeStreaming(
            UUID projectId,
            AgentQuery query,
            Consumer<String> onDelta) {
        return executeInternal(null, projectId, query, null, onDelta);
    }

    /**
     * 执行所有公开入口共享的完整智能体编排流程。
     *
     * <p>方法首先校验项目和问题，再按查询参数检索项目知识库并转换证据，随后构建提示词并进入
     * 模型及工具循环。模型结果有效时，方法解析最终状态、生成请求标识和执行步骤，并记录执行次数、
     * 耗时、证据数量以及可用的令牌用量。只有成功组装结果后才会写入这些完成指标。</p>
     *
     * @param authentication 当前请求的用户认证信息，用于工具权限和审批归属，可以为空
     * @param projectId 限定知识库检索、工具执行和结果归属范围的项目标识
     * @param query 用户问题及检索数量、相似度和服务范围等参数
     * @param conversationId 当前对话的唯一标识，用于关联工具审计信息，可以为空
     * @param onDelta 最终回答文本片段回调；为空时执行非流式模型调用
     * @return 完整的智能体执行结果
     * @throws BusinessException 参数无效、模型没有返回结果或任一受控业务步骤失败时抛出
     */
    private AgentExecutionResult executeInternal(
            Authentication authentication,
            UUID projectId,
            AgentQuery query,
            UUID conversationId,
            Consumer<String> onDelta) {
        long startedNanos = System.nanoTime();
        Observation observation = telemetry.startObservation(
                "opspilot.agent.execution",
                onDelta == null ? "agent execute" : "agent stream execute",
                Map.of("streaming", Boolean.toString(onDelta != null)),
                Map.of(
                        "project.id", projectId == null ? "" : projectId.toString(),
                        "conversation.id", conversationId == null ? "" : conversationId.toString()));
        String outcome = ErrorCode.INTERNAL_ERROR.code();
        Throwable failure = null;
        List<AgentSource> sources = List.of();
        AgentChatResult chatResult = null;
        try (Observation.Scope ignored = observation.openScope()) {
            validate(projectId, query);
            KnowledgeSearchResponse searchResponse = knowledgeSearchService.search(
                    projectId,
                    new KnowledgeSearchRequest(
                            query.query(),
                            query.serviceId(),
                            query.topK(),
                            query.similarityThreshold()));
            sources = searchResponse.hits().stream()
                    .map(AgentSource::from)
                    .toList();
            AgentPrompt prompt = promptBuilder.build(query.query(), sources);
            ToolLoopResult loopResult = invokeModel(
                    authentication, projectId, conversationId, prompt, onDelta);
            chatResult = loopResult.chatResult();
            if (chatResult == null) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_INVALID);
            }
            AgentExecutionStatus status = resolveStatus(sources, chatResult);
            AgentExecutionResult result = new AgentExecutionResult(
                    UUID.randomUUID(),
                    projectId,
                    query.query(),
                    status,
                    chatResult.content(),
                    chatResult.model(),
                    chatResult.fallbackUsed(),
                    sources,
                    buildExecutionSteps(sources, chatResult, loopResult.toolSteps()),
                    Instant.now(),
                    chatResult.promptTokens(),
                    chatResult.completionTokens(),
                    chatResult.totalTokens());
            outcome = result.status().name();
            return result;
        } catch (RuntimeException exception) {
            failure = exception;
            outcome = exception instanceof BusinessException businessException
                    ? businessException.getErrorCode().code()
                    : ErrorCode.INTERNAL_ERROR.code();
            throw exception;
        } finally {
            telemetry.recordAgentExecution(
                    outcome,
                    chatResult != null && chatResult.fallbackUsed(),
                    System.nanoTime() - startedNanos,
                    sources.size(),
                    chatResult == null ? null : chatResult.promptTokens(),
                    chatResult == null ? null : chatResult.completionTokens(),
                    chatResult == null ? null : chatResult.totalTokens());
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 调用模型，并在需要时完成受最大轮数限制的工具调用循环。
     *
     * <p>工具依赖缺失或当前没有启用工具时，方法直接执行一次模型调用。存在工具时，方法把工具目录
     * 注入初始请求，并在每轮中执行模型返回的全部工具调用，再将助手工具请求和工具结果追加到上下文。
     * 流式模式会暂存每轮文本，只有该轮不再请求工具时才转发给调用方。达到最大轮数后会移除工具目录，
     * 强制模型基于已获得的结果生成最终答复，防止无限调用工具。</p>
     *
     * @param authentication 当前请求的用户认证信息，用于工具权限校验，可以为空
     * @param projectId 工具执行所属的项目标识
     * @param conversationId 工具审计和审批关联的对话标识，可以为空
     * @param prompt 已包含用户问题和知识库证据的模型提示词
     * @param onDelta 最终回答文本片段回调；为空时执行非流式模型调用
     * @return 最终模型结果以及可向用户展示的工具执行步骤
     * @throws BusinessException 模型返回空结果、工具权限或执行校验失败时抛出
     */
    private ToolLoopResult invokeModel(
            Authentication authentication,
            UUID projectId,
            UUID conversationId,
            AgentPrompt prompt,
            Consumer<String> onDelta) {
        if (toolRegistryService == null || toolExecutionService == null) {
            AgentChatResult result = onDelta == null
                    ? chatService.complete(prompt)
                    : chatService.stream(prompt, onDelta);
            return new ToolLoopResult(result, List.of());
        }
        List<AgentToolSpec> tools = enabledToolSpecs(authentication, projectId);
        if (tools.isEmpty()) {
            AgentChatResult result = onDelta == null
                    ? chatService.complete(prompt)
                    : chatService.stream(prompt, onDelta);
            return new ToolLoopResult(result, List.of());
        }

        AgentChatRequest request = AgentChatRequest.initial(prompt, tools);
        List<String> toolSteps = new ArrayList<>();
        for (int round = 0; round < properties.maxToolRounds(); round++) {
            List<String> bufferedDeltas = new ArrayList<>();
            AgentChatResult result = onDelta == null
                    ? chatService.complete(request)
                    : chatService.stream(request, bufferedDeltas::add);
            if (result == null) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_INVALID);
            }
            if (result.toolCalls().isEmpty()) {
                if (onDelta != null) {
                    bufferedDeltas.forEach(onDelta);
                }
                return new ToolLoopResult(result, toolSteps);
            }

            request = request.append(AgentMessage.assistant(
                    result.content() == null || result.content().isBlank() ? null : result.content(),
                    result.toolCalls()));
            for (AgentToolCall call : result.toolCalls()) {
                AgentToolExecutionService.AgentToolResult toolResult = toolExecutionService.execute(
                        authentication, projectId, conversationId, call);
                toolSteps.add("已调用工具 " + call.name()
                        + (toolResult.success() ? " 并取得结果" : "，工具返回错误"));
                request = request.append(AgentMessage.tool(
                        call.id(), toolResult.content().toString()));
            }
        }

        // 达到轮数上限后关闭工具目录，要求模型基于已经获得的结果给出最终答复。
        AgentChatRequest finalRequest = new AgentChatRequest(
                request.prompt(), request.messages(), List.of());
        AgentChatResult finalResult = onDelta == null
                ? chatService.complete(finalRequest)
                : chatService.stream(finalRequest, onDelta);
        return new ToolLoopResult(finalResult, toolSteps);
    }

    /**
     * 将当前已启用的工具定义转换为模型可以识别的工具规格。
     *
     * <p>每个工具的输入参数模式会由 JSON 字符串解析为树节点，并与工具名称和说明一起构造模型工具。
     * 返回列表经过不可变复制，避免模型调用期间工具目录被外部修改。</p>
     *
     * @param authentication 当前 Agent 用户，用于查询该用户已批准的写工具任务
     * @param projectId 工具所属项目
     * @return 按工具注册中心返回顺序排列的不可变工具规格列表
     * @throws BusinessException 任一工具的输入参数模式不是合法 JSON 时抛出
     */
    private List<AgentToolSpec> enabledToolSpecs(
            Authentication authentication,
            UUID projectId) {
        Set<String> approvedWriteTools = approvedWriteToolNames(authentication, projectId);
        List<AgentToolSpec> result = new ArrayList<>();
        for (ToolDefinition definition : toolRegistryService.listEnabled()) {
            try {
                JsonNode schema = objectMapper.readTree(definition.inputSchema());
                String description = definition.description();
                if (definition.operationType() == ToolOperationType.WRITE_REQUIRES_APPROVAL) {
                    description = description + (approvedWriteTools.contains(definition.name())
                            ? " 当前用户存在审批通过的固定参数任务；再次调用必须使用审批时的原始参数，系统会执行该任务。"
                            : " 当前调用只会创建人工审批任务，审批通过前不会产生外部写入副作用。");
                }
                result.add(new AgentToolSpec(definition.name(), description, schema));
            } catch (JsonProcessingException exception) {
                throw new BusinessException(ErrorCode.TOOL_SCHEMA_INVALID, "工具 Schema 无法转换为模型工具定义");
            }
        }
        return List.copyOf(result);
    }

    /**
     * 收集当前 Agent 用户拥有的已批准写工具名称。
     *
     * <p>一个工具可能对应多个不同参数的审批任务，因此这里只建立名称集合用于生成工具目录
     * 的状态说明；真正执行时仍由审批指纹逐条精确匹配任务，不能仅凭工具名执行。</p>
     *
     * @param authentication 当前认证信息
     * @param projectId 工具所属项目
     * @return 已批准写工具名称集合
     */
    private Set<String> approvedWriteToolNames(
            Authentication authentication,
            UUID projectId) {
        if (approvalTaskService == null) {
            return Set.of();
        }
        Set<String> names = new HashSet<>();
        for (ApprovalTask task : approvalTaskService.findAgentVisibleApprovedTasks(authentication, projectId)) {
            names.add(task.toolName());
        }
        return Set.copyOf(names);
    }

    /**
     * 校验执行请求中编排器直接负责的必要字段和问题长度。
     *
     * <p>项目标识、问题对象或问题文本为空时，请求会被拒绝；问题长度超过配置上限时也会返回
     * 无效请求错误。检索数量和相似度等参数由其所属组件继续执行更具体的校验。</p>
     *
     * @param projectId 请求所属的项目标识
     * @param query 用户问题及知识库检索参数
     * @throws BusinessException 必要字段为空或问题长度超过配置上限时抛出
     */
    private void validate(UUID projectId, AgentQuery query) {
        if (projectId == null || query == null || query.query() == null || query.query().isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "Agent 问题不能为空");
        }
        if (query.query().length() > properties.maxQuestionCharacters()) {
            throw new BusinessException(
                    ErrorCode.INVALID_REQUEST,
                    "Agent 问题长度不能超过 " + properties.maxQuestionCharacters() + " 个字符");
        }
    }

    /**
     * 根据降级标记和知识库证据数量确定最终执行状态。
     *
     * <p>本地降级状态具有最高优先级；未降级但没有检索到证据时标记为无证据完成；
     * 其余情况标记为正常完成。工具是否被调用不会单独改变最终状态。</p>
     *
     * @param sources 本次知识库检索得到的证据列表
     * @param chatResult 最终模型或本地降级回答
     * @return 与回答生成方式和证据情况匹配的执行状态
     */
    private AgentExecutionStatus resolveStatus(
            List<AgentSource> sources,
            AgentChatResult chatResult) {
        if (chatResult.fallbackUsed()) {
            return AgentExecutionStatus.COMPLETED_WITH_FALLBACK;
        }
        return sources.isEmpty()
                ? AgentExecutionStatus.COMPLETED_WITHOUT_EVIDENCE
                : AgentExecutionStatus.COMPLETED;
    }

    /**
     * 构造可向调用方展示的高层执行步骤。
     *
     * <p>步骤始终包含知识库命中数量和回答生成方式，中间插入实际工具调用结果摘要；如果没有工具调用，
     * 则显式添加未调用工具的说明。返回不可变列表，避免执行结果创建后被调用方修改。</p>
     *
     * @param sources 本次知识库检索得到的证据列表
     * @param chatResult 最终模型或本地降级回答
     * @param toolSteps 工具循环产生的用户可见步骤
     * @return 按实际执行顺序排列的不可变步骤列表
     */
    private List<String> buildExecutionSteps(
            List<AgentSource> sources,
            AgentChatResult chatResult,
            List<String> toolSteps) {
        List<String> steps = new ArrayList<>();
        steps.add("已完成项目范围内的知识库检索，命中 " + sources.size() + " 条证据");
        steps.addAll(toolSteps);
        steps.add(chatResult.fallbackUsed()
                ? "外部模型不可用，已使用本地规则生成回答"
                : "已根据证据和工具结果调用模型生成回答");
        if (toolSteps.isEmpty()) {
            steps.add("本次未产生工具调用");
        }
        return List.copyOf(steps);
    }

    /**
     * 封装工具循环结束后的模型结果和工具执行步骤。
     *
     * @param chatResult 最后一轮模型调用返回的完整结果，可以由调用方继续校验是否为空
     * @param toolSteps 工具循环中按执行顺序生成的高层步骤
     */
    private record ToolLoopResult(AgentChatResult chatResult, List<String> toolSteps) {
        /**
         * 规范化工具执行步骤，并建立不可变快照。
         *
         * <p>传入空列表引用时使用空列表替代；否则复制现有元素，防止外部在工具循环结束后修改
         * 已经封装到结果中的执行步骤。</p>
         */
        private ToolLoopResult {
            toolSteps = toolSteps == null ? List.of() : List.copyOf(toolSteps);
        }
    }
}
