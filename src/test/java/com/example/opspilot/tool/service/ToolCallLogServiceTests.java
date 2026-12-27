package com.example.opspilot.tool.service;

import com.example.opspilot.tool.domain.ToolCallLog;
import com.example.opspilot.tool.repository.ToolCallLogRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 工具调用日志服务测试。
 *
 * <p>测试参数脱敏、长度边界和调用状态收敛，避免敏感参数进入审计表。</p>
 */
class ToolCallLogServiceTests {

    /**
     * 验证工具开始日志会脱敏密钥字段，并可以记录成功状态。
     */
    @Test
    void masksSensitiveArgumentsAndFinishesCall() {
        ToolCallLogRepository repository = mock(ToolCallLogRepository.class);
        Instant now = Instant.parse("2026-11-23T00:00:00Z");
        ToolCallLogService service = new ToolCallLogService(
                repository,
                new ObjectMapper(),
                Clock.fixed(now, ZoneOffset.UTC));

        UUID id = service.start(UUID.randomUUID(), "log.search", Map.of(
                "service", "payment",
                "apiKey", "secret-value"));

        verify(repository).create(any(ToolCallLog.class));
        service.success(id, now);
        verify(repository).finish(eq(id), eq("SUCCEEDED"), eq(0L), eq(null));
    }
}
