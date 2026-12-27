-- OpsPilot 实现步骤六：工具注册中心。
-- 工具定义是全局元数据，负责描述工具名称、参数契约、权限、风险等级和超时边界。

CREATE TABLE tool_definition (
    id UUID PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    display_name VARCHAR(150) NOT NULL,
    description VARCHAR(1000) NOT NULL,
    input_schema JSONB NOT NULL,
    operation_type VARCHAR(40) NOT NULL,
    required_permission VARCHAR(50) NOT NULL,
    risk_level VARCHAR(20) NOT NULL,
    timeout_ms INTEGER NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_tool_definition_name UNIQUE (name),
    CONSTRAINT ck_tool_definition_name
        CHECK (name ~ '^[a-z][a-z0-9._-]{2,99}$'),
    CONSTRAINT ck_tool_definition_operation_type
        CHECK (operation_type IN ('READ_ONLY', 'WRITE_REQUIRES_APPROVAL')),
    CONSTRAINT ck_tool_definition_permission
        CHECK (required_permission IN ('TOOL_READ_EXECUTE', 'TOOL_WRITE_REQUEST')),
    CONSTRAINT ck_tool_definition_risk_level
        CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_tool_definition_timeout
        CHECK (timeout_ms BETWEEN 100 AND 120000),
    CONSTRAINT ck_tool_definition_operation_permission
        CHECK (
            (operation_type = 'READ_ONLY' AND required_permission = 'TOOL_READ_EXECUTE')
            OR
            (operation_type = 'WRITE_REQUIRES_APPROVAL' AND required_permission = 'TOOL_WRITE_REQUEST')
        ),
    CONSTRAINT ck_tool_definition_write_risk
        CHECK (
            operation_type = 'READ_ONLY'
            OR risk_level IN ('HIGH', 'CRITICAL')
        )
);

CREATE INDEX idx_tool_definition_enabled_name
    ON tool_definition (enabled, name);

-- 首批工具只注册元数据，不连接真实日志、监控或工单系统。
-- 后续工具适配器可以依据这些稳定名称实现执行逻辑，而不改变 Agent 的工具目录协议。
INSERT INTO tool_definition (
    id, name, display_name, description, input_schema, operation_type,
    required_permission, risk_level, timeout_ms, enabled
) VALUES
(
    gen_random_uuid(),
    'log.search',
    '查询错误日志',
    '查询指定服务在时间范围内的错误日志摘要，用于故障定位。',
    $$
    {
      "type": "object",
      "properties": {
        "service": {"type": "string", "minLength": 1, "maxLength": 100},
        "keyword": {"type": "string", "minLength": 1, "maxLength": 200},
        "minutes": {"type": "integer", "minimum": 1, "maximum": 1440}
      },
      "required": ["service", "keyword"],
      "additionalProperties": false
    }
    $$::jsonb,
    'READ_ONLY',
    'TOOL_READ_EXECUTE',
    'LOW',
    5000,
    TRUE
),
(
    gen_random_uuid(),
    'metric.query',
    '查询监控指标',
    '查询指定服务的监控指标摘要，用于判断延迟、错误率或资源使用率变化。',
    $$
    {
      "type": "object",
      "properties": {
        "service": {"type": "string", "minLength": 1, "maxLength": 100},
        "metric": {"type": "string", "minLength": 1, "maxLength": 100},
        "minutes": {"type": "integer", "minimum": 1, "maximum": 1440}
      },
      "required": ["service", "metric"],
      "additionalProperties": false
    }
    $$::jsonb,
    'READ_ONLY',
    'TOOL_READ_EXECUTE',
    'MEDIUM',
    5000,
    TRUE
),
(
    gen_random_uuid(),
    'incident.create',
    '创建故障工单',
    '根据故障分析结果创建待审批的故障工单，不会直接修改线上服务状态。',
    $$
    {
      "type": "object",
      "properties": {
        "title": {"type": "string", "minLength": 1, "maxLength": 200},
        "summary": {"type": "string", "minLength": 1, "maxLength": 2000},
        "service": {"type": "string", "minLength": 1, "maxLength": 100}
      },
      "required": ["title", "summary", "service"],
      "additionalProperties": false
    }
    $$::jsonb,
    'WRITE_REQUIRES_APPROVAL',
    'TOOL_WRITE_REQUEST',
    'HIGH',
    10000,
    TRUE
)
ON CONFLICT (name) DO NOTHING;
