package com.example.opspilot.evaluation.service;

import com.example.opspilot.agent.domain.AgentExecutionResult;
import com.example.opspilot.agent.domain.AgentExecutionStatus;
import com.example.opspilot.agent.service.AgentOrchestrator;
import com.example.opspilot.evaluation.config.EvaluationProperties;
import com.example.opspilot.evaluation.domain.EvaluationCase;
import com.example.opspilot.evaluation.domain.EvaluationCategory;
import com.example.opspilot.evaluation.domain.EvaluationRunOptions;
import com.example.opspilot.evaluation.domain.EvaluationRunResult;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Agent 评测应用服务测试。
 */
class AgentEvaluationServiceTests {

    /**
     * 验证评测服务会按分类和数量筛选题目，并在一题异常时继续执行后续题目。
     */
    @Test
    void runsSelectedCasesAndContinuesAfterCaseError() {
        EvaluationProperties properties = properties();
        EvaluationMetricCalculator calculator = new EvaluationMetricCalculator(properties);
        UUID projectId = UUID.randomUUID();
        EvaluationCase first = evaluationCase("one", EvaluationCategory.NO_ANSWER);
        EvaluationCase second = evaluationCase("two", EvaluationCategory.NO_ANSWER);
        AgentEvaluationDataset dataset = new AgentEvaluationDataset() {
            @Override
            public List<EvaluationCase> cases() {
                return List.of(first, second);
            }

            @Override
            public String version() {
                return "test-v1";
            }
        };
        AgentOrchestrator orchestrator = new AgentOrchestrator() {
            private int calls;

            @Override
            public AgentExecutionResult execute(UUID ignoredProjectId,
                                                 com.example.opspilot.agent.domain.AgentQuery ignoredQuery) {
                if (calls++ == 0) {
                    throw new IllegalStateException("model unavailable");
                }
                return result();
            }
        };

        AgentEvaluationService service = new AgentEvaluationService(
                orchestrator, dataset, calculator, properties);
        EvaluationRunResult run = service.run(
                null,
                projectId,
                new EvaluationRunOptions(2, EvaluationCategory.NO_ANSWER, false));

        assertThat(run.datasetVersion()).isEqualTo("test-v1");
        assertThat(run.cases()).hasSize(2);
        assertThat(run.metrics().errorCaseCount()).isEqualTo(1);
        assertThat(run.metrics().evaluatedCaseCount()).isEqualTo(2);
    }

    /**
     * 验证 failFast 会在第一道异常题目后停止，且不会伪造未运行题目的结果。
     */
    @Test
    void stopsAfterFirstErrorWhenFailFastEnabled() {
        EvaluationProperties properties = properties();
        EvaluationMetricCalculator calculator = new EvaluationMetricCalculator(properties);
        UUID projectId = UUID.randomUUID();
        EvaluationCase first = evaluationCase("one", EvaluationCategory.FACTUAL_QA);
        EvaluationCase second = evaluationCase("two", EvaluationCategory.FACTUAL_QA);
        AgentEvaluationDataset dataset = new AgentEvaluationDataset() {
            @Override
            public List<EvaluationCase> cases() {
                return List.of(first, second);
            }

            @Override
            public String version() {
                return "test-v1";
            }
        };
        AgentOrchestrator orchestrator = new AgentOrchestrator() {
            @Override
            public AgentExecutionResult execute(UUID ignoredProjectId,
                                                 com.example.opspilot.agent.domain.AgentQuery ignoredQuery) {
                throw new IllegalStateException("model unavailable");
            }
        };

        AgentEvaluationService service = new AgentEvaluationService(
                orchestrator, dataset, calculator, properties);
        EvaluationRunResult run = service.run(
                null,
                projectId,
                new EvaluationRunOptions(2, null, true));

        assertThat(run.cases()).hasSize(1);
        assertThat(run.metrics().errorCaseCount()).isEqualTo(1);
    }

    /**
     * 构造测试使用的评测配置。
     */
    private EvaluationProperties properties() {
        return new EvaluationProperties(
                true,
                "classpath:evaluation/opspilot-evaluation-cases.json",
                100,
                new BigDecimal("0.00015"),
                new BigDecimal("0.00060"));
    }

    /**
     * 构造最小评测题目。
     */
    private EvaluationCase evaluationCase(String id, EvaluationCategory category) {
        return new EvaluationCase(
                id,
                category,
                "没有足够证据的问题",
                null,
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(AgentExecutionStatus.COMPLETED_WITH_FALLBACK),
                false);
    }

    /**
     * 构造可被判分器接受的最小 Agent 结果。
     */
    private AgentExecutionResult result() {
        return new AgentExecutionResult(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "没有足够证据的问题",
                AgentExecutionStatus.COMPLETED_WITH_FALLBACK,
                "知识库没有返回足够证据。",
                "local-fallback",
                true,
                List.of(),
                List.of("本次未产生工具调用"),
                Instant.now());
    }
}
