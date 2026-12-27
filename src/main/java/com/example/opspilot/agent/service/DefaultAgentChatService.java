package com.example.opspilot.agent.service;

import com.example.opspilot.agent.config.AgentProperties;
import com.example.opspilot.agent.domain.AgentChatRequest;
import com.example.opspilot.agent.domain.AgentMessage;
import com.example.opspilot.agent.domain.AgentPrompt;
import com.example.opspilot.agent.domain.AgentSource;
import com.example.opspilot.agent.domain.AgentToolCall;
import com.example.opspilot.agent.domain.AgentToolSpec;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.micrometer.observation.Observation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * 智能体模型交互服务的默认实现。
 *
 * <p>远程模式调用与 OpenAI 协议兼容的聊天补全接口，并支持标准的工具定义、工具调用
 * 和工具结果消息；本地模式或远程调用失败时，则按照配置使用确定性的本地规则生成回答。</p>
 */
@Service
public class DefaultAgentChatService implements AgentChatService {

    private static final Logger log = LoggerFactory.getLogger(DefaultAgentChatService.class);
    private static final String FALLBACK_MODEL = "local-fallback";

    private final AgentProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final OpsPilotTelemetry telemetry;
    private volatile HttpClient httpClient;

    /**
     * 使用应用配置和共享的 JSON 映射器创建服务实例。
     *
     * <p>构造过程中会把模型请求超时同时设置为连接超时和读取超时，并创建以规范化模型地址
     * 为基础地址的同步客户端。传入共享映射器可以保证请求和响应的 JSON 行为与应用全局配置一致。</p>
     *
     * @param properties 模型开关、地址、认证信息、超时和生成参数等配置
     * @param objectMapper 用于构造请求、解析响应和处理工具参数的 JSON 映射器
     * @param telemetry 模型调用指标和 OpenTelemetry 业务跨度组件
     */
    @Autowired
    public DefaultAgentChatService(
            AgentProperties properties,
            ObjectMapper objectMapper,
            OpsPilotTelemetry telemetry) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.telemetry = telemetry;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        int timeoutMillis = Math.toIntExact(Math.min(properties.timeout().toMillis(), Integer.MAX_VALUE));
        requestFactory.setConnectTimeout(timeoutMillis);
        requestFactory.setReadTimeout(timeoutMillis);
        this.restClient = RestClient.builder()
                .baseUrl(normalizeBaseUrl(properties.baseUrl()))
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * 使用共享 JSON 映射器和内存可观测性组件创建服务。
     *
     * <p>该构造方法保留给单元测试及手工创建实例的调用方；Spring 生产环境使用包含
     * {@link OpsPilotTelemetry} 参数的构造方法。</p>
     *
     * @param properties 模型配置
     * @param objectMapper JSON 映射器
     */
    public DefaultAgentChatService(AgentProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, OpsPilotTelemetry.noOp());
    }

    /**
     * 使用默认 JSON 映射器创建服务实例。
     *
     * <p>该构造方法主要供无需注入 Spring 依赖的场景使用，例如单元测试或手工创建实例；
     * 生产环境通常应优先使用接收共享 JSON 映射器的构造方法。</p>
     *
     * @param properties 模型开关、地址、认证信息、超时和生成参数等配置
     */
    public DefaultAgentChatService(AgentProperties properties) {
        this(properties, new ObjectMapper());
    }

    /**
     * 根据单个提示词执行一次非流式对话。
     *
     * <p>该入口会把提示词转换为不包含工具定义的初始对话请求，再交给完整请求入口统一处理，
     * 因而远程调用、异常转换和本地降级行为与 {@link #complete(AgentChatRequest)} 完全一致。</p>
     *
     * @param prompt 包含用户问题、系统约束和知识库证据的提示词
     * @return 模型回答或本地降级回答
     */
    @Override
    public AgentChatResult complete(AgentPrompt prompt) {
        return complete(AgentChatRequest.initial(prompt, List.of()));
    }

    /**
     * 根据完整对话上下文执行一次非流式对话。
     *
     * <p>当配置允许远程调用时，方法优先请求远程模型。远程客户端异常或响应结构异常会触发
     * 配置控制的降级流程；如果禁用了降级，则统一抛出模型不可用业务异常。远程模式不可用时，
     * 方法会根据启用状态和降级开关决定直接生成本地回答，还是报告模型不可用。</p>
     *
     * @param request 包含历史消息、提示词和可用工具定义的对话请求
     * @return 远程模型回答或确定性的本地降级回答
     * @throws BusinessException 远程模型不可用且配置禁止本地降级时抛出
     */
    @Override
    public AgentChatResult complete(AgentChatRequest request) {
        long startedNanos = System.nanoTime();
        Observation observation = telemetry.startObservation(
                "opspilot.model.call",
                "model complete",
                Map.of(
                        "mode", properties.mode(),
                        "streaming", "false"),
                Map.of("model.requested", properties.model()));
        String outcome = ErrorCode.INTERNAL_ERROR.code();
        Throwable failure = null;
        AgentChatResult result = null;
        try (Observation.Scope ignored = observation.openScope()) {
            result = completeInternal(request);
            outcome = "success";
            observation.highCardinalityKeyValue("model.actual", result.model());
            observation.lowCardinalityKeyValue("fallback", Boolean.toString(result.fallbackUsed()));
            return result;
        } catch (RuntimeException exception) {
            failure = exception;
            outcome = exception instanceof BusinessException businessException
                    ? businessException.getErrorCode().code()
                    : ErrorCode.AGENT_MODEL_UNAVAILABLE.code();
            throw exception;
        } finally {
            telemetry.recordModelCall(
                    outcome,
                    properties.mode(),
                    false,
                    result != null && result.fallbackUsed(),
                    System.nanoTime() - startedNanos,
                    result == null ? null : result.promptTokens(),
                    result == null ? null : result.completionTokens(),
                    result == null ? null : result.totalTokens());
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 执行非流式模型调用的原始业务逻辑。
     *
     * <p>公共入口在本方法外统一建立指标和链路跨度；流式降级路径也直接复用本方法，
     * 避免一次流式请求被重复统计为两次模型调用。</p>
     *
     * @param request 完整模型请求
     * @return 远程结果或本地降级结果
     */
    private AgentChatResult completeInternal(AgentChatRequest request) {
        if (canCallRemoteModel()) {
            try {
                return requestRemoteModel(request);
            } catch (RestClientException | IllegalStateException exception) {
                log.warn("Agent 远程模型调用失败，将按照配置选择兜底策略，mode={}", properties.mode());
                if (!properties.fallbackEnabled()) {
                    throw new BusinessException(ErrorCode.AGENT_MODEL_UNAVAILABLE);
                }
            }
        }
        if (!properties.fallbackEnabled() && properties.enabled()) {
            throw new BusinessException(ErrorCode.AGENT_MODEL_UNAVAILABLE);
        }
        return buildFallbackResult(request.prompt());
    }

    /**
     * 根据单个提示词执行流式对话，并逐段通知调用方。
     *
     * <p>该入口会创建不包含工具定义的初始对话请求，再交给完整的流式入口处理。
     * 回调的调用顺序与最终回答中的文本顺序保持一致。</p>
     *
     * @param prompt 包含用户问题、系统约束和知识库证据的提示词
     * @param onDelta 接收每一段新增回答文本的回调函数
     * @return 汇总全部增量后的最终对话结果
     */
    @Override
    public AgentChatResult stream(AgentPrompt prompt, Consumer<String> onDelta) {
        return stream(AgentChatRequest.initial(prompt, List.of()), onDelta);
    }

    /**
     * 根据完整对话上下文执行流式对话，并逐段通知调用方。
     *
     * <p>远程模型不可调用时，方法先按非流式流程获得完整结果，再按固定长度模拟增量输出。
     * 远程流式请求失败且允许降级时，也会生成本地回答并分段回调；禁止降级时则报告模型不可用。
     * 回调在当前请求线程中同步执行，调用方不应在回调内执行长时间阻塞操作。</p>
     *
     * @param request 包含历史消息、提示词和可用工具定义的对话请求
     * @param onDelta 接收每一段新增回答文本的回调函数
     * @return 汇总文本、模型信息和工具调用后的最终对话结果
     * @throws BusinessException 远程流式调用失败且配置禁止本地降级时抛出
     */
    @Override
    public AgentChatResult stream(AgentChatRequest request, Consumer<String> onDelta) {
        long startedNanos = System.nanoTime();
        Observation observation = telemetry.startObservation(
                "opspilot.model.call",
                "model stream",
                Map.of(
                        "mode", properties.mode(),
                        "streaming", "true"),
                Map.of("model.requested", properties.model()));
        String outcome = ErrorCode.INTERNAL_ERROR.code();
        Throwable failure = null;
        AgentChatResult result = null;
        try (Observation.Scope ignored = observation.openScope()) {
            result = streamInternal(request, onDelta);
            outcome = "success";
            observation.highCardinalityKeyValue("model.actual", result.model());
            observation.lowCardinalityKeyValue("fallback", Boolean.toString(result.fallbackUsed()));
            return result;
        } catch (RuntimeException exception) {
            failure = exception;
            outcome = exception instanceof BusinessException businessException
                    ? businessException.getErrorCode().code()
                    : ErrorCode.AGENT_MODEL_UNAVAILABLE.code();
            throw exception;
        } finally {
            telemetry.recordModelCall(
                    outcome,
                    properties.mode(),
                    true,
                    result != null && result.fallbackUsed(),
                    System.nanoTime() - startedNanos,
                    result == null ? null : result.promptTokens(),
                    result == null ? null : result.completionTokens(),
                    result == null ? null : result.totalTokens());
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 执行流式模型调用的原始业务逻辑。
     *
     * @param request 完整模型请求
     * @param onDelta 接收增量文本的回调
     * @return 汇总后的模型结果
     */
    private AgentChatResult streamInternal(AgentChatRequest request, Consumer<String> onDelta) {
        if (!canCallRemoteModel()) {
            AgentChatResult result = completeInternal(request);
            emitChunks(result.content(), onDelta);
            return result;
        }
        try {
            return requestRemoteModelStream(request, onDelta);
        } catch (RestClientException | IllegalStateException exception) {
            log.warn("Agent 增量模型调用失败，将按照配置选择兜底策略，mode={}", properties.mode());
            if (!properties.fallbackEnabled()) {
                throw new BusinessException(ErrorCode.AGENT_MODEL_UNAVAILABLE);
            }
            AgentChatResult result = buildFallbackResult(request.prompt());
            emitChunks(result.content(), onDelta);
            return result;
        }
    }

    /**
     * 判断当前配置是否具备调用远程模型的必要条件。
     *
     * <p>只有服务已启用、运行模式为 OpenAI 兼容模式，并且接口密钥非空时才返回真。
     * 该检查只验证静态配置，不会探测远程服务的网络可用性。</p>
     *
     * @return 满足远程调用配置条件时返回 {@code true}，否则返回 {@code false}
     */
    private boolean canCallRemoteModel() {
        return properties.enabled()
                && "openai-compatible".equals(properties.mode())
                && properties.apiKey() != null
                && !properties.apiKey().isBlank();
    }

    /**
     * 向远程聊天补全接口发送非流式请求并解析响应。
     *
     * <p>请求使用持有者令牌认证，并把完整对话转换为兼容协议的 JSON 请求体。响应体解析和
     * 业务完整性校验由 {@link #parseCompletionResponse(JsonNode)} 负责。</p>
     *
     * @param request 待发送的完整对话请求
     * @return 由远程响应转换得到的对话结果
     * @throws RestClientException 远程请求发送失败或返回无法正常读取的响应时抛出
     * @throws IllegalStateException 远程响应缺少有效回答或工具调用时抛出
     */
    private AgentChatResult requestRemoteModel(AgentChatRequest request) {
        JsonNode response = restClient.post()
                .uri("chat/completions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .body(buildRequestBody(request, false))
                .retrieve()
                .body(JsonNode.class);
        return parseCompletionResponse(response);
    }

    /**
     * 解析非流式聊天补全响应，并校验核心字段是否完整。
     *
     * <p>方法读取第一条候选回答，提取文本、工具调用、模型名称和令牌用量。回答文本为空时
     * 仍允许仅返回工具调用；文本和工具调用同时缺失则视为无效响应。模型名称缺失时使用配置值。</p>
     *
     * @param response 远程聊天补全接口返回的 JSON 根节点
     * @return 标准化后的对话结果
     * @throws IllegalStateException 候选列表、消息内容、回答文本和工具调用不符合最低要求时抛出
     */
    private AgentChatResult parseCompletionResponse(JsonNode response) {
        if (response == null || !response.path("choices").isArray() || response.path("choices").isEmpty()) {
            throw new IllegalStateException("模型返回的 choices 为空");
        }
        JsonNode message = response.path("choices").path(0).path("message");
        if (message.isMissingNode() || message.isNull()) {
            throw new IllegalStateException("模型返回的 message 为空");
        }
        String content = nullableText(message.get("content"));
        List<AgentToolCall> toolCalls = parseToolCalls(message.path("tool_calls"));
        if ((content == null || content.isBlank()) && toolCalls.isEmpty()) {
            throw new IllegalStateException("模型没有返回回答或工具调用");
        }
        String model = response.path("model").asText(properties.model());
        JsonNode usage = response.path("usage");
        Integer promptTokens = usage.isObject() ? nullableInt(usage.get("prompt_tokens")) : null;
        Integer completionTokens = usage.isObject() ? nullableInt(usage.get("completion_tokens")) : null;
        Integer totalTokens = usage.isObject() ? nullableInt(usage.get("total_tokens")) : null;
        return new AgentChatResult(
                content == null ? "" : content.trim(),
                model == null || model.isBlank() ? properties.model() : model,
                false,
                promptTokens,
                completionTokens,
                totalTokens,
                toolCalls);
    }

    /**
     * 发送远程流式请求，消费服务端事件流并汇总最终结果。
     *
     * <p>方法使用延迟初始化的 JDK HTTP 客户端逐行读取响应，每一行交由
     * {@link #parseStreamLine(String, StreamState, Consumer)} 解析。网络异常会转换为状态异常；
     * 线程被中断时会先恢复中断标记再抛出异常。流结束后会同时整理文本和分片工具调用。</p>
     *
     * @param request 待发送的完整对话请求
     * @param onDelta 接收每一段新增回答文本的回调函数
     * @return 汇总全部流式事件后的对话结果
     * @throws IllegalStateException 请求失败、响应状态异常、事件无效或未返回有效内容时抛出
     */
    private AgentChatResult requestRemoteModelStream(
            AgentChatRequest request,
            Consumer<String> onDelta) {
        StreamState state = new StreamState(properties.model());
        try {
            String requestJson = objectMapper.writeValueAsString(buildRequestBody(request, true));
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(normalizeBaseUrl(properties.baseUrl()) + "chat/completions"))
                    .timeout(properties.timeout())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey())
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson))
                    .build();
            HttpResponse<Stream<String>> response = httpClient().send(
                    httpRequest,
                    HttpResponse.BodyHandlers.ofLines());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("流式模型响应状态异常");
            }
            try (Stream<String> lines = response.body()) {
                lines.forEach(line -> parseStreamLine(line, state, onDelta));
            }
        } catch (IOException exception) {
            throw new IllegalStateException("流式模型网络请求失败", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("流式模型请求被中断", exception);
        }
        List<AgentToolCall> toolCalls = state.toolCalls(objectMapper);
        if (state.content.isEmpty() && toolCalls.isEmpty()) {
            throw new IllegalStateException("流式模型未返回回答或工具调用");
        }
        return new AgentChatResult(state.content.toString(), state.model, false,
                null, null, null, toolCalls);
    }

    /**
     * 解析一行服务端事件数据，并更新流式响应状态。
     *
     * <p>非数据行、结束标记和空事件会被忽略。有效事件中的文本会立即追加到结果并触发回调；
     * 模型名称会覆盖初始配置值；工具调用则按索引累计编号、名称和可能被拆分的参数字符串，
     * 以便流结束后统一组装。</p>
     *
     * @param line 从流式响应中读取的一行原始文本
     * @param state 当前请求共享的流式累计状态
     * @param onDelta 接收新增回答文本的回调函数
     * @throws IllegalStateException 数据行中的 JSON 无法解析时抛出
     */
    private void parseStreamLine(String line, StreamState state, Consumer<String> onDelta) {
        if (!line.startsWith("data:")) {
            return;
        }
        String data = line.substring("data:".length()).trim();
        if ("[DONE]".equals(data) || data.isBlank()) {
            return;
        }
        try {
            JsonNode node = objectMapper.readTree(data);
            JsonNode deltaNode = node.path("choices").path(0).path("delta");
            String delta = nullableText(deltaNode.get("content"));
            if (delta != null && !delta.isEmpty()) {
                state.content.append(delta);
                onDelta.accept(delta);
            }
            String model = node.path("model").asText("");
            if (!model.isBlank()) {
                state.model = model;
            }
            JsonNode toolCalls = deltaNode.path("tool_calls");
            if (toolCalls.isArray()) {
                for (JsonNode toolCall : toolCalls) {
                    int index = toolCall.path("index").asInt(state.calls.size());
                    ToolCallAccumulator accumulator = state.calls.computeIfAbsent(
                            index, ignored -> new ToolCallAccumulator());
                    String id = toolCall.path("id").asText("");
                    if (!id.isBlank()) {
                        accumulator.id = id;
                    }
                    JsonNode function = toolCall.path("function");
                    String name = function.path("name").asText("");
                    if (!name.isBlank()) {
                        accumulator.name = name;
                    }
                    String arguments = function.path("arguments").asText("");
                    if (!arguments.isEmpty()) {
                        accumulator.arguments.append(arguments);
                    }
                }
            }
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("流式模型事件格式无效", exception);
        }
    }

    /**
     * 把领域对话请求转换为远程聊天补全接口需要的 JSON 请求体。
     *
     * <p>请求体包含模型参数、流式开关和全部历史消息。消息会保留空内容、工具调用编号以及
     * 助手产生的工具调用；存在工具目录时，还会写入函数名称、说明、参数模式，并允许模型
     * 自动选择是否调用工具。</p>
     *
     * @param request 包含消息历史和工具目录的领域请求
     * @param stream 是否要求远程接口以流式形式返回结果
     * @return 可直接序列化为远程协议请求体的 JSON 对象
     */
    private ObjectNode buildRequestBody(AgentChatRequest request, boolean stream) {
        ObjectNode body = objectMapper.createObjectNode()
                .put("model", properties.model())
                .put("temperature", properties.temperature())
                .put("max_tokens", properties.maxTokens())
                .put("stream", stream);
        ArrayNode messages = body.putArray("messages");
        for (AgentMessage source : request.messages()) {
            ObjectNode message = messages.addObject().put("role", source.role());
            if (source.content() == null) {
                message.putNull("content");
            } else {
                message.put("content", source.content());
            }
            if (source.toolCallId() != null) {
                message.put("tool_call_id", source.toolCallId());
            }
            if (!source.toolCalls().isEmpty()) {
                ArrayNode calls = message.putArray("tool_calls");
                for (AgentToolCall call : source.toolCalls()) {
                    ObjectNode function = objectMapper.createObjectNode()
                            .put("name", call.name())
                            .put("arguments", call.arguments().toString());
                    calls.addObject()
                            .put("id", call.id())
                            .put("type", "function")
                            .set("function", function);
                }
            }
        }
        if (!request.tools().isEmpty()) {
            ArrayNode tools = body.putArray("tools");
            for (AgentToolSpec spec : request.tools()) {
                ObjectNode function = objectMapper.createObjectNode()
                        .put("name", spec.name())
                        .put("description", spec.description())
                        .set("parameters", spec.parameters());
                tools.addObject().put("type", "function").set("function", function);
            }
            body.put("tool_choice", "auto");
        }
        return body;
    }

    /**
     * 将非流式响应中的工具调用数组转换为领域对象列表。
     *
     * <p>缺少函数名称的条目会被跳过，缺少调用编号的条目会按有效条目顺序生成编号。
     * 参数既可以是 JSON 对象，也可以是包含 JSON 的字符串；字符串无法解析时会保留为文本节点，
     * 从而避免因为单个参数格式异常而丢失整条工具调用。</p>
     *
     * @param callsNode 远程响应中的工具调用节点
     * @return 不可变的工具调用列表；节点不是数组时返回空列表
     */
    private List<AgentToolCall> parseToolCalls(JsonNode callsNode) {
        if (!callsNode.isArray()) {
            return List.of();
        }
        List<AgentToolCall> calls = new ArrayList<>();
        int index = 0;
        for (JsonNode node : callsNode) {
            JsonNode function = node.path("function");
            String name = function.path("name").asText("");
            if (name.isBlank()) {
                continue;
            }
            String id = node.path("id").asText("");
            if (id.isBlank()) {
                id = "call-" + index;
            }
            JsonNode rawArgumentNode = function.get("arguments");
            JsonNode arguments;
            if (rawArgumentNode != null && rawArgumentNode.isObject()) {
                arguments = rawArgumentNode;
            } else {
                String rawArguments = rawArgumentNode == null
                        ? "{}"
                        : rawArgumentNode.asText("{}");
                try {
                    arguments = objectMapper.readTree(rawArguments);
                } catch (JsonProcessingException exception) {
                    arguments = JsonNodeFactory.instance.textNode(rawArguments);
                }
            }
            calls.add(new AgentToolCall(id, name, arguments));
            index++;
        }
        return List.copyOf(calls);
    }

    /**
     * 安全读取 JSON 节点的文本值。
     *
     * @param node 待读取的 JSON 节点，可以为 {@code null}
     * @return 节点不存在或值为 JSON 空值时返回 {@code null}，否则返回其文本表示
     */
    private String nullableText(JsonNode node) {
        return node == null || node.isNull() || node.isMissingNode() ? null : node.asText(null);
    }

    /**
     * 安全读取 JSON 节点的整数值。
     *
     * @param node 待读取的 JSON 节点，可以为 {@code null}
     * @return 节点是数值时返回整数值，否则返回 {@code null}
     */
    private Integer nullableInt(JsonNode node) {
        return node == null || node.isNull() || !node.isNumber() ? null : node.asInt();
    }

    /**
     * 获取用于流式请求的共享 HTTP 客户端。
     *
     * <p>客户端采用带易失字段的双重检查方式延迟初始化，既避免没有流式请求时创建额外资源，
     * 也保证多个线程首次访问时只发布一个完成构造的实例。连接超时沿用模型配置。</p>
     *
     * @return 可在线程间复用的 HTTP 客户端
     */
    private HttpClient httpClient() {
        HttpClient current = httpClient;
        if (current == null) {
            synchronized (this) {
                current = httpClient;
                if (current == null) {
                    current = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
                    httpClient = current;
                }
            }
        }
        return current;
    }

    /**
     * 将完整回答按固定上限切分，并依次模拟增量回调。
     *
     * <p>该方法用于本地降级或非流式结果的流式适配。每段最多包含 200 个 Java 字符单元；
     * 内容为空时不会触发回调。</p>
     *
     * @param content 需要发送给调用方的完整回答
     * @param onDelta 接收每一段回答文本的回调函数
     */
    private void emitChunks(String content, Consumer<String> onDelta) {
        if (content == null || content.isEmpty()) {
            return;
        }
        for (int start = 0; start < content.length(); start += 200) {
            onDelta.accept(content.substring(start, Math.min(content.length(), start + 200)));
        }
    }

    /**
     * 根据提示词中的知识库证据生成确定性的本地降级回答。
     *
     * <p>回答固定包含结论、证据和建议步骤三个部分。有检索证据时逐条保留引用和正文；
     * 没有证据时明确声明无法确认原因。建议步骤始终强调结合实时信息验证，并要求高风险操作
     * 先经过审批，避免把相似度检索结果直接当作执行依据。</p>
     *
     * @param prompt 包含用户问题和知识库证据的提示词
     * @return 标记为本地降级、模型名称固定为本地降级模型的对话结果
     */
    private AgentChatResult buildFallbackResult(AgentPrompt prompt) {
        StringBuilder answer = new StringBuilder();
        answer.append("### 结论\n");
        if (prompt.sources().isEmpty()) {
            answer.append("知识库没有返回足够证据，当前无法确认故障原因。\n\n");
        } else {
            answer.append("以下结论仅根据知识库检索结果整理，仍需要结合实时日志和监控确认：\n\n");
        }
        answer.append("### 证据\n");
        if (prompt.sources().isEmpty()) {
            answer.append("暂无可引用证据。\n\n");
        } else {
            for (int index = 0; index < prompt.sources().size(); index++) {
                AgentSource source = prompt.sources().get(index);
                answer.append("[证据").append(index + 1).append("] ")
                        .append(source.citation()).append("：")
                        .append(source.content()).append("\n");
            }
            answer.append("\n");
        }
        answer.append("### 建议步骤\n")
                .append("1. 结合故障发生时间检查相关服务的错误日志和请求延迟。\n")
                .append("2. 对照上述证据逐项验证，不要仅凭相似度结果直接执行变更操作。\n")
                .append("3. 如需重启、回滚或修改数据，应先创建审批请求并等待授权。\n");
        return new AgentChatResult(answer.toString(), FALLBACK_MODEL, true);
    }

    /**
     * 规范化远程服务基础地址，确保后续可以直接拼接相对接口路径。
     *
     * @param baseUrl 配置的远程服务基础地址
     * @return 非空且以斜杠结尾的基础地址；未配置时返回本地主机占位地址
     */
    private String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return "http://localhost/";
        }
        return baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
    }

    /**
     * 保存一次流式模型请求在多个事件之间共享的累计状态。
     *
     * <p>状态同时记录已接收的回答文本、按远程索引排序的工具调用分片以及最近一次出现的模型名称。
     * 每个流式请求都会创建独立实例，因此内部集合和文本缓冲区不需要额外同步。</p>
     */
    private static final class StreamState {
        private final StringBuilder content = new StringBuilder();
        private final Map<Integer, ToolCallAccumulator> calls = new LinkedHashMap<>();
        private String model;

        /**
         * 创建流式累计状态，并以配置中的模型名称作为初始值。
         *
         * @param model 尚未从响应事件获得模型名称时使用的默认值
         */
        private StreamState(String model) {
            this.model = model;
        }

        /**
         * 将累计的工具调用分片整理为不可变领域对象列表。
         *
         * <p>没有函数名称的累计项会被忽略；缺少调用编号时按有效项顺序生成编号；参数缓冲区为空时
         * 使用空对象，参数不是合法 JSON 时则保留为文本节点，确保上层仍能审计原始模型输出。</p>
         *
         * @param mapper 用于解析累计参数字符串的 JSON 映射器
         * @return 按远程调用索引顺序排列的不可变工具调用列表
         */
        private List<AgentToolCall> toolCalls(ObjectMapper mapper) {
            List<AgentToolCall> result = new ArrayList<>();
            int index = 0;
            for (ToolCallAccumulator accumulator : calls.values()) {
                if (accumulator.name == null || accumulator.name.isBlank()) {
                    continue;
                }
                JsonNode arguments;
                try {
                    arguments = mapper.readTree(accumulator.arguments.length() == 0
                            ? "{}" : accumulator.arguments.toString());
                } catch (JsonProcessingException exception) {
                    arguments = JsonNodeFactory.instance.textNode(accumulator.arguments.toString());
                }
                result.add(new AgentToolCall(
                        accumulator.id == null || accumulator.id.isBlank() ? "call-" + index : accumulator.id,
                        accumulator.name,
                        arguments));
                index++;
            }
            return List.copyOf(result);
        }
    }

    /**
     * 累计单个流式工具调用在多个事件中分批到达的字段。
     *
     * <p>调用编号和函数名称在远程事件首次提供时记录，参数片段则按照接收顺序持续追加，
     * 最终由 {@link StreamState#toolCalls(ObjectMapper)} 统一解析。</p>
     */
    private static final class ToolCallAccumulator {
        private String id;
        private String name;
        private final StringBuilder arguments = new StringBuilder();
    }
}
