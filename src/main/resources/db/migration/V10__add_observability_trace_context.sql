-- 为关键业务审计和工具调用日志增加 OpenTelemetry 链路关联字段。
-- trace_id 与 span_id 只保存标准十六进制标识，不保存 baggage、认证令牌或请求正文。

ALTER TABLE audit_event
    ADD COLUMN trace_id VARCHAR(32),
    ADD COLUMN span_id VARCHAR(16);

ALTER TABLE tool_call_log
    ADD COLUMN trace_id VARCHAR(32),
    ADD COLUMN span_id VARCHAR(16);

CREATE INDEX idx_audit_trace_created
    ON audit_event (trace_id, created_at DESC);

CREATE INDEX idx_tool_call_trace_created
    ON tool_call_log (trace_id, created_at DESC);
