package com.example.opspilot.common.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * OpsPilot 业务可观测性的统一入口。
 *
 * <p>该组件同时负责两类数据：第一类是 Prometheus 可以聚合的低基数指标，例如执行次数、
 * 耗时、命中数量和令牌用量；第二类是 OpenTelemetry 链路中的业务跨度。所有业务模块通过
 * 本组件使用同一套命名和标签约束，避免各模块随意使用项目标识、会话标识等高基数字段作为
 * Prometheus 标签，从而造成时序数量失控。</p>
 *
 * <p>项目、会话和审批任务标识只作为 Observation 的高基数字段进入链路，不会进入指标标签。
 * 工具名、执行状态和操作类型来自受控枚举或注册中心，可以安全地作为低基数标签使用。</p>
 */
@Component
public class OpsPilotTelemetry {

    private static final String UNKNOWN = "unknown";

    private final MeterRegistry meterRegistry;
    private final ObservationRegistry observationRegistry;
    private final Tracer tracer;

    /**
     * 创建生产环境使用的可观测性组件。
     *
     * @param meterRegistry Spring Boot 管理的指标注册表；接入 Prometheus 后指标会自动导出
     * @param observationRegistry Spring Boot 管理的 Observation 注册表，用于创建业务跨度
     * @param tracerProvider 可选的 Micrometer Tracer；关闭链路追踪时允许不存在
     */
    @Autowired
    public OpsPilotTelemetry(
            MeterRegistry meterRegistry,
            ObservationRegistry observationRegistry,
            ObjectProvider<Tracer> tracerProvider) {
        this(meterRegistry, observationRegistry, tracerProvider.getIfAvailable());
    }

    /**
     * 创建可显式指定 Tracer 的可观测性组件。
     *
     * <p>该构造方法主要供单元测试使用。传入 {@code null} 时，指标仍然正常记录，
     * 但审计记录不会附带 traceId 和 spanId。</p>
     *
     * @param meterRegistry 指标注册表
     * @param observationRegistry Observation 注册表
     * @param tracer 当前链路追踪器，可以为空
     */
    public OpsPilotTelemetry(
            MeterRegistry meterRegistry,
            ObservationRegistry observationRegistry,
            Tracer tracer) {
        this.meterRegistry = meterRegistry;
        this.observationRegistry = observationRegistry;
        this.tracer = tracer;
    }

    /**
     * 创建一个不依赖 Spring 容器的测试实例。
     *
     * <p>测试实例使用传入的指标注册表和空 Observation 注册表，不会创建或导出真实链路。</p>
     *
     * @param meterRegistry 测试希望检查的指标注册表
     * @return 不发送链路数据的可观测性组件
     */
    public static OpsPilotTelemetry forTests(MeterRegistry meterRegistry) {
        return new OpsPilotTelemetry(meterRegistry, ObservationRegistry.NOOP, (Tracer) null);
    }

    /**
     * 创建一个完全独立的无链路测试实例。
     *
     * @return 使用内存指标注册表的测试组件
     */
    public static OpsPilotTelemetry noOp() {
        return forTests(new SimpleMeterRegistry());
    }

    /**
     * 启动一个业务 Observation。
     *
     * <p>低基数字段会同时进入指标和链路，高基数字段只进入链路。调用方必须使用
     * {@link #finishObservation(Observation, String, Throwable)} 结束 Observation，通常应放在
     * {@code finally} 块中，确保异常路径也能关闭跨度。</p>
     *
     * @param name 稳定的 Observation 名称，同时作为指标基础名称
     * @param contextualName 在 Jaeger 中展示的可读跨度名称
     * @param lowCardinalityTags 取值集合受控的低基数标签
     * @param highCardinalityTags 只写入链路的高基数字段
     * @return 已启动但尚未结束的 Observation
     */
    public Observation startObservation(
            String name,
            String contextualName,
            Map<String, String> lowCardinalityTags,
            Map<String, String> highCardinalityTags) {
        Observation observation = Observation.createNotStarted(name, observationRegistry)
                .contextualName(contextualName);
        if (lowCardinalityTags != null) {
            lowCardinalityTags.forEach((key, value) ->
                    observation.lowCardinalityKeyValue(key, normalizeTag(value)));
        }
        if (highCardinalityTags != null) {
            highCardinalityTags.forEach((key, value) -> {
                if (value != null && !value.isBlank()) {
                    observation.highCardinalityKeyValue(key, value);
                }
            });
        }
        return observation.start();
    }

    /**
     * 结束业务 Observation，并写入统一结果标签和异常信息。
     *
     * @param observation 待结束的 Observation，可以为空
     * @param outcome 稳定结果，例如 success、failed 或业务错误码
     * @param error 原始异常；仅交给追踪系统记录类型和堆栈，不写入 Prometheus 标签
     */
    public void finishObservation(Observation observation, String outcome, Throwable error) {
        if (observation == null) {
            return;
        }
        observation.lowCardinalityKeyValue("outcome", normalizeTag(outcome));
        if (error != null) {
            observation.error(error);
        }
        observation.stop();
    }

    /**
     * 记录一次 Agent 完整编排的指标。
     *
     * @param status Agent 最终状态或稳定错误码
     * @param fallback 是否使用本地降级回答
     * @param elapsedNanos 总耗时，单位为纳秒
     * @param sourceCount 最终返回的知识库证据数量
     * @param promptTokens 输入令牌数，可以为空
     * @param completionTokens 输出令牌数，可以为空
     * @param totalTokens 总令牌数，可以为空
     */
    public void recordAgentExecution(
            String status,
            boolean fallback,
            long elapsedNanos,
            int sourceCount,
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens) {
        Tags tags = Tags.of(
                "status", normalizeTag(status),
                "fallback", Boolean.toString(fallback));
        counter("opspilot.agent.executions", tags).increment();
        timer("opspilot.agent.execution.duration", tags).record(elapsedNanos, TimeUnit.NANOSECONDS);
        summary("opspilot.agent.sources", tags).record(Math.max(0, sourceCount));
        recordTokenSummary("opspilot.agent.tokens", "prompt", promptTokens);
        recordTokenSummary("opspilot.agent.tokens", "completion", completionTokens);
        recordTokenSummary("opspilot.agent.tokens", "total", totalTokens);
    }

    /**
     * 记录一次知识库 RAG 检索。
     *
     * @param outcome success 或稳定错误码
     * @param elapsedNanos 检索总耗时，包含问题向量化和重排
     * @param hitCount 最终命中片段数量
     */
    public void recordKnowledgeSearch(String outcome, long elapsedNanos, int hitCount) {
        Tags tags = Tags.of("outcome", normalizeTag(outcome));
        counter("opspilot.rag.searches", tags).increment();
        timer("opspilot.rag.search.duration", tags).record(elapsedNanos, TimeUnit.NANOSECONDS);
        summary("opspilot.rag.hits", tags).record(Math.max(0, hitCount));
    }

    /**
     * 记录一次模型调用，包括本地降级调用。
     *
     * @param outcome success 或稳定错误码
     * @param mode 模型运行模式，例如 local 或 openai-compatible
     * @param streaming 是否使用流式协议
     * @param fallback 是否返回本地降级结果
     * @param elapsedNanos 模型调用耗时
     * @param promptTokens 输入令牌数，可以为空
     * @param completionTokens 输出令牌数，可以为空
     * @param totalTokens 总令牌数，可以为空
     */
    public void recordModelCall(
            String outcome,
            String mode,
            boolean streaming,
            boolean fallback,
            long elapsedNanos,
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens) {
        Tags tags = Tags.of(
                "outcome", normalizeTag(outcome),
                "mode", normalizeTag(mode),
                "streaming", Boolean.toString(streaming),
                "fallback", Boolean.toString(fallback));
        counter("opspilot.model.calls", tags).increment();
        timer("opspilot.model.call.duration", tags).record(elapsedNanos, TimeUnit.NANOSECONDS);
        recordTokenSummary("opspilot.model.tokens", "prompt", promptTokens);
        recordTokenSummary("opspilot.model.tokens", "completion", completionTokens);
        recordTokenSummary("opspilot.model.tokens", "total", totalTokens);
    }

    /**
     * 记录一次 Agent 工具调用。
     *
     * @param toolName 工具注册中心中的稳定名称
     * @param operationType READ_ONLY、WRITE_REQUIRES_APPROVAL 或 unknown
     * @param outcome success 或稳定错误码
     * @param elapsedNanos 工具协调流程总耗时
     */
    public void recordToolCall(
            String toolName,
            String operationType,
            String outcome,
            long elapsedNanos) {
        Tags tags = Tags.of(
                "tool", normalizeTag(toolName),
                "operation", normalizeTag(operationType),
                "outcome", normalizeTag(outcome));
        counter("opspilot.tool.calls", tags).increment();
        timer("opspilot.tool.call.duration", tags).record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    /**
     * 记录一次外部运维数据源 HTTP 调用。
     *
     * <p>来源只允许使用 Loki、Prometheus 等代码内固定值，结果只允许使用成功、空结果、超时、
     * 不可用和映射缺失等有限状态，因此可以安全地作为 Prometheus 低基数标签。具体项目和服务
     * 不进入该指标，避免随项目数量增加产生大量时序。</p>
     *
     * @param source 固定数据源类型，例如 loki 或 prometheus
     * @param outcome 有限调用结果
     * @param elapsedNanos 外部调用和响应解析总耗时
     */
    public void recordOperationalDataSource(
            String source,
            String outcome,
            long elapsedNanos) {
        Tags tags = Tags.of(
                "source", normalizeTag(source),
                "outcome", normalizeTag(outcome));
        counter("opspilot.operational.source.calls", tags).increment();
        timer("opspilot.operational.source.duration", tags)
                .record(Math.max(0L, elapsedNanos), TimeUnit.NANOSECONDS);
    }

    /**
     * 记录一次获批故障工单向本地或外部系统的交付调用。
     *
     * <p>提供方和结果均为代码或配置枚举中的有限值，不把项目、工单标题、外部项目路径等
     * 高基数字段放入 Prometheus 标签。具体任务与项目只记录在 OpenTelemetry 跨度中。</p>
     *
     * @param provider local、gitlab、mcp 等稳定提供方名称
     * @param outcome created、reused、timeout、unavailable 等有限结果
     * @param elapsedNanos 外部恢复查询和创建流程总耗时
     */
    public void recordIncidentDelivery(
            String provider,
            String outcome,
            long elapsedNanos) {
        Tags tags = Tags.of(
                "provider", normalizeTag(provider),
                "outcome", normalizeTag(outcome));
        counter("opspilot.incident.deliveries", tags).increment();
        timer("opspilot.incident.delivery.duration", tags)
                .record(Math.max(0L, elapsedNanos), TimeUnit.NANOSECONDS);
    }

    /**
     * 记录一次 Agent 持续评测运行。
     *
     * <p>结果标签只使用 passed、failed 或 error 等有限状态。项目、运行标识和题目集版本
     * 不进入 Prometheus 标签，而是由调用方写入 OpenTelemetry 高基数字段。</p>
     *
     * @param outcome 质量门禁结果或执行错误
     * @param elapsedNanos 完整评测运行耗时
     * @param evaluatedCaseCount 实际执行题目数
     * @param passRate 当前运行整体通过率，范围为 0 到 1
     */
    public void recordEvaluationRun(
            String outcome,
            long elapsedNanos,
            int evaluatedCaseCount,
            double passRate) {
        Tags tags = Tags.of("outcome", normalizeTag(outcome));
        counter("opspilot.evaluation.runs", tags).increment();
        timer("opspilot.evaluation.run.duration", tags)
                .record(Math.max(0L, elapsedNanos), TimeUnit.NANOSECONDS);
        summary("opspilot.evaluation.cases", tags).record(Math.max(0, evaluatedCaseCount));
        summary("opspilot.evaluation.pass.rate", tags)
                .record(Math.max(0D, Math.min(1D, passRate)));
    }

    /**
     * 记录审批任务的创建、决策或执行操作。
     *
     * @param operation create、approve、reject 或 execute
     * @param outcome 最终状态或稳定错误码
     * @param elapsedNanos 当前操作耗时
     * @param waitingMillis 从任务创建到作出决策的等待时间；其他操作传空
     */
    public void recordApprovalOperation(
            String operation,
            String outcome,
            long elapsedNanos,
            Long waitingMillis) {
        Tags tags = Tags.of(
                "operation", normalizeTag(operation),
                "outcome", normalizeTag(outcome));
        counter("opspilot.approval.operations", tags).increment();
        timer("opspilot.approval.operation.duration", tags).record(elapsedNanos, TimeUnit.NANOSECONDS);
        if (waitingMillis != null) {
            approvalWaitTimer(Tags.of("decision", normalizeTag(operation)))
                    .record(Math.max(0L, waitingMillis), TimeUnit.MILLISECONDS);
        }
    }

    /**
     * 读取当前线程正在使用的 traceId 和 spanId。
     *
     * <p>该方法只返回追踪标识，不返回 baggage、认证信息或完整跨度内容，可安全用于审计关联。</p>
     *
     * @return 当前链路标识；未启用追踪或当前没有跨度时返回空标识
     */
    public TraceIdentifiers currentTraceIdentifiers() {
        if (tracer == null) {
            return TraceIdentifiers.empty();
        }
        Span span = tracer.currentSpan();
        if (span == null || span.context() == null) {
            return TraceIdentifiers.empty();
        }
        return new TraceIdentifiers(span.context().traceId(), span.context().spanId());
    }

    /**
     * 获取或注册计数器。
     */
    private Counter counter(String name, Iterable<Tag> tags) {
        return Counter.builder(name).tags(tags).register(meterRegistry);
    }

    /**
     * 获取或注册带直方图和常用服务等级边界的耗时指标。
     */
    private Timer timer(String name, Iterable<Tag> tags) {
        return Timer.builder(name)
                .tags(tags)
                .publishPercentileHistogram()
                .serviceLevelObjectives(
                        Duration.ofMillis(100),
                        Duration.ofMillis(500),
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(30))
                .register(meterRegistry);
    }

    /**
     * 获取或注册审批等待时间指标。
     *
     * <p>审批等待通常明显长于一次 HTTP 或模型调用，因此使用 30 秒到 30 分钟的独立边界。
     * 如果沿用普通操作的 30 秒最大边界，Prometheus 只能把大多数人工审批归入正无穷桶，
     * 无法可靠估算 P95。</p>
     */
    private Timer approvalWaitTimer(Iterable<Tag> tags) {
        return Timer.builder("opspilot.approval.wait.duration")
                .tags(tags)
                .publishPercentileHistogram()
                .serviceLevelObjectives(
                        Duration.ofSeconds(30),
                        Duration.ofMinutes(1),
                        Duration.ofMinutes(5),
                        Duration.ofMinutes(15),
                        Duration.ofMinutes(30))
                .register(meterRegistry);
    }

    /**
     * 获取或注册分布摘要，用于记录证据数和令牌数等非时间数据。
     */
    private DistributionSummary summary(String name, Iterable<Tag> tags) {
        return DistributionSummary.builder(name).tags(tags).register(meterRegistry);
    }

    /**
     * 仅在模型返回令牌统计时写入分布摘要。
     */
    private void recordTokenSummary(String metricName, String type, Integer tokens) {
        if (tokens != null && tokens >= 0) {
            summary(metricName, Tags.of("type", type)).record(tokens);
        }
    }

    /**
     * 把空标签转换为统一值，避免不同注册表对 null 的处理不一致。
     */
    private String normalizeTag(String value) {
        return value == null || value.isBlank() ? UNKNOWN : value;
    }

    /**
     * 可保存到审计记录中的当前链路标识。
     *
     * @param traceId OpenTelemetry trace 标识
     * @param spanId OpenTelemetry span 标识
     */
    public record TraceIdentifiers(String traceId, String spanId) {

        /**
         * 创建未关联链路的空标识。
         *
         * @return 两个字段都为空的标识
         */
        public static TraceIdentifiers empty() {
            return new TraceIdentifiers(null, null);
        }
    }
}
