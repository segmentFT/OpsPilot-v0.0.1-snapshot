package com.example.opspilot.common.observability;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 统一可观测性组件的单元测试。
 *
 * <p>测试关注稳定指标名称、标签和数值是否可以被 Micrometer 查询，不依赖真实 Prometheus
 * 或 Jaeger 服务，因而可以在普通单元测试阶段快速发现指标重命名和漏记问题。</p>
 */
class OpsPilotTelemetryTests {

    /**
     * 验证 Agent、RAG、模型、工具和审批指标均会写入注册表。
     */
    @Test
    void recordsCoreBusinessMetrics() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        OpsPilotTelemetry telemetry = OpsPilotTelemetry.forTests(registry);

        telemetry.recordAgentExecution("COMPLETED", false, 1_000_000L, 3, 10, 5, 15);
        telemetry.recordKnowledgeSearch("success", 2_000_000L, 4);
        telemetry.recordModelCall("success", "local", false, true,
                3_000_000L, null, null, null);
        telemetry.recordToolCall("log.search", "READ_ONLY", "success", 4_000_000L);
        telemetry.recordOperationalDataSource("loki", "success", 4_500_000L);
        telemetry.recordIncidentDelivery("gitlab", "created", 4_800_000L);
        telemetry.recordApprovalOperation("approve", "APPROVED", 5_000_000L, 1_500L);

        assertThat(registry.get("opspilot.agent.executions").counter().count()).isEqualTo(1D);
        assertThat(registry.get("opspilot.rag.hits").summary().totalAmount()).isEqualTo(4D);
        assertThat(registry.get("opspilot.model.calls").counter().count()).isEqualTo(1D);
        assertThat(registry.get("opspilot.tool.calls").counter().count()).isEqualTo(1D);
        assertThat(registry.get("opspilot.operational.source.calls").counter().count()).isEqualTo(1D);
        assertThat(registry.get("opspilot.incident.deliveries").counter().count()).isEqualTo(1D);
        assertThat(registry.get("opspilot.approval.wait.duration").timer().count()).isEqualTo(1L);
    }

    /**
     * 验证无追踪后端时仍然可以安全创建和结束业务 Observation。
     */
    @Test
    void supportsNoOpObservationRegistry() {
        OpsPilotTelemetry telemetry = OpsPilotTelemetry.noOp();
        Observation observation = telemetry.startObservation(
                "opspilot.test.operation",
                "test operation",
                Map.of("operation", "test"),
                Map.of("resource.id", "resource-1"));

        try (Observation.Scope ignored = observation.openScope()) {
            assertThat(observation).isNotNull();
        } finally {
            telemetry.finishObservation(observation, "success", null);
        }

        assertThat(telemetry.currentTraceIdentifiers().traceId()).isNull();
        assertThat(telemetry.currentTraceIdentifiers().spanId()).isNull();
    }
}
