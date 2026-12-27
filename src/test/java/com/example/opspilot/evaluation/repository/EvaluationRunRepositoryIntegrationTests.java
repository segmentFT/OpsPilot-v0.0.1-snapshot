package com.example.opspilot.evaluation.repository;

import com.example.opspilot.OpsPilotApplication;
import com.example.opspilot.evaluation.domain.EvaluationCaseResult;
import com.example.opspilot.evaluation.domain.EvaluationCaseStatus;
import com.example.opspilot.evaluation.domain.EvaluationCategory;
import com.example.opspilot.evaluation.domain.EvaluationMetrics;
import com.example.opspilot.evaluation.domain.EvaluationQualityGateResult;
import com.example.opspilot.evaluation.domain.EvaluationQualityGateStatus;
import com.example.opspilot.evaluation.domain.EvaluationRunResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Agent 评测历史 PostgreSQL 集成测试。
 *
 * <p>测试使用真实 pgvector PostgreSQL 17 执行全部 Flyway 迁移，验证 V14 表结构、JSONB 报告
 * 往返转换、项目隔离、历史排序和同范围质量基线选择。</p>
 */
@Testcontainers
@SpringBootTest(classes = OpsPilotApplication.class)
class EvaluationRunRepositoryIntegrationTests {

    /** 使用真实 PostgreSQL 校验 JSONB 和部分索引查询语义。 */
    @Container
    private static final PostgreSQLContainer<?> POSTGRESQL = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg17")
                    .asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("opspilot")
            .withUsername("opspilot")
            .withPassword("opspilot_evaluation_test_password");

    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");

    @Autowired
    private EvaluationRunRepository repository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * 注入容器数据库和测试专用安全配置。
     */
    @DynamicPropertySource
    static void registerApplicationProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRESQL::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRESQL::getUsername);
        registry.add("spring.datasource.password", POSTGRESQL::getPassword);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.data.redis.repositories.enabled", () -> "false");
        registry.add("management.health.redis.enabled", () -> "false");
        registry.add("opspilot.security.jwt.issuer", () -> "opspilot-evaluation-test");
        registry.add(
                "opspilot.security.jwt.secret",
                () -> "opspilot-evaluation-test-secret-with-more-than-32-bytes");
    }

    /**
     * 为每个测试建立两个独立项目，并清理上一次测试留下的评测历史。
     */
    @BeforeEach
    void prepareProjects() {
        jdbcTemplate.update("DELETE FROM agent_evaluation_run");
        jdbcTemplate.update("DELETE FROM project WHERE id IN (?, ?)", PROJECT_ID, OTHER_PROJECT_ID);
        jdbcTemplate.update(
                "INSERT INTO project (id, name) VALUES (?, ?), (?, ?)",
                PROJECT_ID,
                "评测项目",
                OTHER_PROJECT_ID,
                "其他项目");
    }

    /**
     * 验证完整报告可以往返保存，并且其他项目无法通过运行 UUID 越权读取。
     */
    @Test
    void savesJsonReportAndEnforcesProjectScopeOnRead() {
        EvaluationRunResult run = run(
                UUID.randomUUID(),
                PROJECT_ID,
                Instant.parse("2026-12-06T01:00:00Z"),
                EvaluationQualityGateStatus.PASSED,
                null);

        repository.save(run);

        EvaluationRunResult restored = repository.findById(PROJECT_ID, run.runId()).orElseThrow();
        assertThat(restored).isEqualTo(run);
        assertThat(restored.cases()).singleElement()
                .extracting(EvaluationCaseResult::answerExcerpt)
                .isEqualTo("根据运行手册检查网关超时。中文摘要会安全保留。");
        assertThat(repository.findById(OTHER_PROJECT_ID, run.runId())).isEmpty();
    }

    /**
     * 验证基线只选择同项目、同题目集版本、同分类范围且通过门禁的最近运行。
     */
    @Test
    void selectsLatestComparablePassedRunAsBaseline() {
        EvaluationRunResult older = run(
                UUID.randomUUID(),
                PROJECT_ID,
                Instant.parse("2026-12-06T01:00:00Z"),
                EvaluationQualityGateStatus.PASSED,
                null);
        EvaluationRunResult newerFailed = run(
                UUID.randomUUID(),
                PROJECT_ID,
                Instant.parse("2026-12-06T02:00:00Z"),
                EvaluationQualityGateStatus.FAILED,
                older.runId());
        repository.save(older);
        repository.save(newerFailed);

        EvaluationRunResult baseline = repository.findLatestPassedBaseline(
                PROJECT_ID,
                "v2.0",
                EvaluationCategory.INCIDENT_DIAGNOSIS).orElseThrow();

        assertThat(baseline.runId()).isEqualTo(older.runId());
        assertThat(repository.findRecent(PROJECT_ID, 10))
                .extracting(EvaluationRunResult::runId)
                .containsExactly(newerFailed.runId(), older.runId());
    }

    /**
     * 构造可由 Jackson 完整往返转换的评测运行。
     */
    private EvaluationRunResult run(
            UUID runId,
            UUID projectId,
            Instant finishedAt,
            EvaluationQualityGateStatus gateStatus,
            UUID baselineRunId) {
        EvaluationCaseResult caseResult = new EvaluationCaseResult(
                "incident-001",
                EvaluationCategory.INCIDENT_DIAGNOSIS,
                EvaluationCaseStatus.PASSED,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                120L,
                100,
                40,
                140,
                "COMPLETED",
                "根据运行手册检查网关超时。中文摘要会安全保留。",
                List.of("payment-runbook.md（第1段）"),
                List.of("log.search"),
                "全部规则通过");
        EvaluationMetrics metrics = new EvaluationMetrics(
                1,
                1,
                0,
                0,
                1,
                1.0D,
                1,
                1.0D,
                1,
                1.0D,
                0,
                0D,
                120L,
                120D,
                120L,
                true,
                100,
                40,
                140,
                new BigDecimal("0.000039"),
                List.of(new EvaluationMetrics.EvaluationCategorySummary(
                        EvaluationCategory.INCIDENT_DIAGNOSIS,
                        1,
                        1,
                        1.0D)));
        return new EvaluationRunResult(
                runId,
                projectId,
                "v2.0",
                EvaluationCategory.INCIDENT_DIAGNOSIS,
                false,
                finishedAt.minusSeconds(2),
                finishedAt,
                metrics,
                new EvaluationQualityGateResult(
                        gateStatus,
                        1.0D,
                        0D,
                        baselineRunId,
                        baselineRunId == null ? null : 1.0D,
                        baselineRunId == null ? null : 0D,
                        gateStatus == EvaluationQualityGateStatus.PASSED
                                ? List.of()
                                : List.of("测试门禁未通过")),
                List.of(caseResult));
    }
}
