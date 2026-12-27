package com.example.opspilot.audit.service;

import com.example.opspilot.audit.domain.AuditEvent;
import com.example.opspilot.audit.repository.AuditRepository;
import com.example.opspilot.auth.service.ProjectAuthorizationService;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 审计服务单元测试。
 */
class AuditServiceTests {

    /**
     * 验证审计服务会规范化字段并写入指定时间的追加事件。
     */
    @Test
    void recordsBoundedAuditEvent() {
        AuditRepository repository = mock(AuditRepository.class);
        ProjectAuthorizationService authorizationService = mock(ProjectAuthorizationService.class);
        Instant now = Instant.parse("2026-11-23T00:00:00Z");
        AuditService service = new AuditService(
                repository,
                authorizationService,
                Clock.fixed(now, ZoneOffset.UTC));
        UUID actorId = UUID.randomUUID();

        AuditEvent event = service.record(
                actorId,
                " AGENT_EXECUTE_COMPLETED ",
                " CONVERSATION ",
                " conversation-1 ",
                " 已完成 ");

        assertThat(event.actorId()).isEqualTo(actorId);
        assertThat(event.action()).isEqualTo("AGENT_EXECUTE_COMPLETED");
        assertThat(event.resourceType()).isEqualTo("CONVERSATION");
        assertThat(event.resourceId()).isEqualTo("conversation-1");
        assertThat(event.createdAt()).isEqualTo(now);
        verify(repository).append(event);
    }

    /**
     * 验证当前链路标识会随审计事件持久化，便于从管理员审计接口跳转到 Jaeger。
     */
    @Test
    void recordsCurrentTraceIdentifiers() {
        AuditRepository repository = mock(AuditRepository.class);
        ProjectAuthorizationService authorizationService = mock(ProjectAuthorizationService.class);
        Tracer tracer = mock(Tracer.class);
        Span span = mock(Span.class);
        TraceContext context = mock(TraceContext.class);
        when(tracer.currentSpan()).thenReturn(span);
        when(span.context()).thenReturn(context);
        when(context.traceId()).thenReturn("0123456789abcdef0123456789abcdef");
        when(context.spanId()).thenReturn("0123456789abcdef");
        OpsPilotTelemetry telemetry = new OpsPilotTelemetry(
                new SimpleMeterRegistry(), ObservationRegistry.NOOP, tracer);
        AuditService service = new AuditService(
                repository,
                authorizationService,
                telemetry,
                Clock.fixed(Instant.parse("2026-11-27T00:00:00Z"), ZoneOffset.UTC));

        AuditEvent event = service.record(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "APPROVAL_EXECUTED",
                "APPROVAL_TASK",
                UUID.randomUUID().toString(),
                "审批任务执行完成");

        assertThat(event.traceId()).isEqualTo("0123456789abcdef0123456789abcdef");
        assertThat(event.spanId()).isEqualTo("0123456789abcdef");
        verify(repository).append(event);
    }
}
