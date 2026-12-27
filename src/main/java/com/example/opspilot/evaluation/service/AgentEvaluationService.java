package com.example.opspilot.evaluation.service;

import com.example.opspilot.agent.domain.AgentExecutionResult;
import com.example.opspilot.agent.service.AgentOrchestrator;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.example.opspilot.evaluation.config.EvaluationProperties;
import com.example.opspilot.evaluation.domain.EvaluationCase;
import com.example.opspilot.evaluation.domain.EvaluationCaseResult;
import com.example.opspilot.evaluation.domain.EvaluationMetrics;
import com.example.opspilot.evaluation.domain.EvaluationQualityGateResult;
import com.example.opspilot.evaluation.domain.EvaluationRunOptions;
import com.example.opspilot.evaluation.domain.EvaluationRunResult;
import com.example.opspilot.evaluation.repository.EvaluationRunRepository;
import io.micrometer.observation.Observation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Agent 评测运行应用服务。
 *
 * <p>服务按顺序执行版本化题目集，并对每道题单独记录耗时和判分结果。评测调用复用现有
 * {@link AgentOrchestrator}，因此知识库检索、模型调用、工具权限、审批和审计仍然走生产代码路径。
 * 一道题异常时默认继续执行后续题目，避免单个外部依赖故障掩盖其他能力的评测结果。</p>
 */
@Service
public class AgentEvaluationService {

    private final AgentOrchestrator agentOrchestrator;
    private final AgentEvaluationDataset dataset;
    private final EvaluationMetricCalculator metricCalculator;
    private final EvaluationProperties properties;
    private final EvaluationRunRepository runRepository;
    private final EvaluationQualityGate qualityGate;
    private final OpsPilotTelemetry telemetry;

    /**
     * 创建 Agent 评测应用服务。
     *
     * @param agentOrchestrator 线上 Agent 编排入口
     * @param dataset 版本化评测题目提供者
     * @param metricCalculator 单题判分和聚合指标计算器
     * @param properties 评测开关和默认题目数配置
     * @param runRepository 评测历史和基线仓储
     * @param qualityGate 固定阈值与基线回退判定器
     * @param telemetry Prometheus 指标和 OpenTelemetry 业务跨度入口
     */
    @Autowired
    public AgentEvaluationService(
            AgentOrchestrator agentOrchestrator,
            AgentEvaluationDataset dataset,
            EvaluationMetricCalculator metricCalculator,
            EvaluationProperties properties,
            EvaluationRunRepository runRepository,
            EvaluationQualityGate qualityGate,
            OpsPilotTelemetry telemetry) {
        this.agentOrchestrator = agentOrchestrator;
        this.dataset = dataset;
        this.metricCalculator = metricCalculator;
        this.properties = properties;
        this.runRepository = runRepository;
        this.qualityGate = qualityGate;
        this.telemetry = telemetry;
    }

    /**
     * 创建不依赖数据库和指标注册表的评测服务。
     *
     * <p>该构造方法保留给纯单元测试使用；生产环境由 Spring 调用上方完整构造方法，
     * 因而真实请求始终会保存评测历史并记录质量门禁指标。</p>
     *
     * @param agentOrchestrator 线上 Agent 编排入口
     * @param dataset 版本化评测题目提供者
     * @param metricCalculator 单题判分和聚合指标计算器
     * @param properties 评测配置
     */
    AgentEvaluationService(
            AgentOrchestrator agentOrchestrator,
            AgentEvaluationDataset dataset,
            EvaluationMetricCalculator metricCalculator,
            EvaluationProperties properties) {
        this(
                agentOrchestrator,
                dataset,
                metricCalculator,
                properties,
                EvaluationRunRepository.noOp(),
                new EvaluationQualityGate(properties),
                OpsPilotTelemetry.noOp());
    }

    /**
     * 执行一次评测运行。
     *
     * @param authentication 当前管理员认证信息；会传递给 Agent，以保留工具权限和审批上下文
     * @param projectId 被评测项目唯一标识
     * @param options 分类、数量和失败处理选项
     * @return 包含逐题结果和聚合指标的评测报告
     * @throws BusinessException 评测被关闭或筛选后没有题目时抛出
     */
    public EvaluationRunResult run(
            Authentication authentication,
            UUID projectId,
            EvaluationRunOptions options) {
        if (!properties.enabled()) {
            throw new BusinessException(ErrorCode.AGENT_EVALUATION_DISABLED);
        }
        if (projectId == null) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "评测项目不能为空");
        }
        EvaluationRunOptions actualOptions = options == null
                ? EvaluationRunOptions.defaults(properties.maxCases())
                : options;
        List<EvaluationCase> selectedCases = selectCases(actualOptions);
        if (selectedCases.isEmpty()) {
            throw new BusinessException(ErrorCode.AGENT_EVALUATION_EMPTY);
        }

        UUID runId = UUID.randomUUID();
        long runStartedNanos = System.nanoTime();
        Instant startedAt = Instant.now();
        Observation observation = telemetry.startObservation(
                "opspilot.evaluation.run",
                "opspilot.evaluation.run",
                Map.of(),
                Map.of(
                        "evaluation.run.id", runId.toString(),
                        "project.id", projectId.toString(),
                        "dataset.version", dataset.version()));
        String outcome = "error";
        Throwable failure = null;
        int evaluatedCaseCount = 0;
        double passRate = 0D;
        try {
            List<EvaluationCaseResult> results = new java.util.ArrayList<>();
            for (EvaluationCase evaluationCase : selectedCases) {
                long caseStartedNanos = System.nanoTime();
                try {
                    AgentExecutionResult executionResult = agentOrchestrator.execute(
                            authentication,
                            projectId,
                            evaluationCase.toAgentQuery());
                    long durationMillis = elapsedMillis(caseStartedNanos);
                    results.add(metricCalculator.evaluate(evaluationCase, executionResult, durationMillis));
                } catch (RuntimeException exception) {
                    long durationMillis = elapsedMillis(caseStartedNanos);
                    results.add(metricCalculator.error(
                            evaluationCase,
                            durationMillis,
                            safeExceptionMessage(exception)));
                    if (actualOptions.failFast()) {
                        break;
                    }
                }
            }
            Instant finishedAt = Instant.now();
            EvaluationMetrics metrics = metricCalculator.summarize(results);
            Optional<EvaluationRunResult> baseline = runRepository.findLatestPassedBaseline(
                    projectId,
                    dataset.version(),
                    actualOptions.category());
            EvaluationQualityGateResult gateResult = qualityGate.evaluate(metrics, baseline);
            EvaluationRunResult runResult = new EvaluationRunResult(
                    runId,
                    projectId,
                    dataset.version(),
                    actualOptions.category(),
                    actualOptions.failFast(),
                    startedAt,
                    finishedAt,
                    metrics,
                    gateResult,
                    results);
            runRepository.save(runResult);
            outcome = gateResult.status().name().toLowerCase(java.util.Locale.ROOT);
            evaluatedCaseCount = metrics.evaluatedCaseCount();
            passRate = gateResult.passRate();
            return runResult;
        } catch (RuntimeException exception) {
            failure = exception;
            throw exception;
        } finally {
            telemetry.recordEvaluationRun(
                    outcome,
                    System.nanoTime() - runStartedNanos,
                    evaluatedCaseCount,
                    passRate);
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 返回可供管理员查看的当前评测集题目。
     *
     * <p>题目本身只包含公开测试问题和关键词，调用方仍需通过运行接口才能得到 Agent 输出。
     * 返回副本避免控制器修改缓存。</p>
     *
     * @return 评测集全部题目
     */
    public List<EvaluationCase> listCases() {
        return List.copyOf(dataset.cases());
    }

    /**
     * 查询项目最近完成的评测运行。
     *
     * @param projectId 项目标识
     * @param limit 客户端期望的最大数量；为空时返回最近 20 条
     * @return 按完成时间倒序排列的评测报告
     */
    public List<EvaluationRunResult> listRuns(UUID projectId, Integer limit) {
        requireProjectId(projectId);
        int normalizedLimit = limit == null ? 20 : limit;
        if (normalizedLimit < 1) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "评测历史查询数量必须大于 0");
        }
        return runRepository.findRecent(projectId, Math.min(normalizedLimit, 100));
    }

    /**
     * 查询项目内的一次完整评测报告。
     *
     * @param projectId 项目标识
     * @param runId 评测运行标识
     * @return 完整评测报告
     * @throws BusinessException 运行不存在或属于其他项目时抛出
     */
    public EvaluationRunResult getRun(UUID projectId, UUID runId) {
        requireProjectId(projectId);
        if (runId == null) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "评测运行标识不能为空");
        }
        return runRepository.findById(projectId, runId)
                .orElseThrow(() -> new BusinessException(ErrorCode.AGENT_EVALUATION_RUN_NOT_FOUND));
    }

    /**
     * 按分类、数量和稳定 ID 选择题目，并拒绝重复题目 ID。
     */
    private List<EvaluationCase> selectCases(EvaluationRunOptions options) {
        List<EvaluationCase> allCases = dataset.cases();
        Set<String> seenIds = new HashSet<>();
        for (EvaluationCase evaluationCase : allCases) {
            if (!seenIds.add(evaluationCase.id())) {
                throw new IllegalStateException("评测集存在重复题目 id：" + evaluationCase.id());
            }
        }
        return allCases.stream()
                .filter(evaluationCase -> options.category() == null
                        || evaluationCase.category() == options.category())
                // 服务端配置是成本和外部依赖保护上限，请求体中的数量不能突破该上限。
                .limit(Math.min(options.maxCases(), properties.maxCases()))
                .toList();
    }

    /**
     * 校验评测历史接口必须提供项目范围。
     */
    private void requireProjectId(UUID projectId) {
        if (projectId == null) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "评测项目不能为空");
        }
    }

    /**
     * 将纳秒耗时转换为至少为零的毫秒值。
     */
    private long elapsedMillis(long startedNanos) {
        return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    /**
     * 只保留异常类型和有限长度的安全摘要，避免评测报告泄露 SQL、令牌或下游原始响应。
     */
    private String safeExceptionMessage(RuntimeException exception) {
        String type = exception == null ? "RuntimeException" : exception.getClass().getSimpleName();
        String message = exception == null ? "" : exception.getMessage();
        if (message == null || message.isBlank()) {
            return "评测执行异常：" + type;
        }
        String normalized = message.replaceAll("[\\r\\n\\t]+", " ").trim();
        return "评测执行异常：" + type + " - "
                + (normalized.length() > 160 ? normalized.substring(0, 160) + "…" : normalized);
    }
}
