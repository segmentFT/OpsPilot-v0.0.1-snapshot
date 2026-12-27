-- OpsPilot 实现步骤七：高风险操作审批、幂等请求与受控执行。
-- V1 中的 approval_task 只是占位结构，本迁移在保留兼容状态的同时补齐实际业务字段。

ALTER TABLE approval_task
    DROP CONSTRAINT ck_approval_status;

ALTER TABLE approval_task
    ADD COLUMN project_id UUID,
    ADD COLUMN requester_id UUID,
    ADD COLUMN tool_definition_id UUID,
    ADD COLUMN tool_name VARCHAR(100),
    ADD COLUMN request_arguments JSONB,
    ADD COLUMN request_hash VARCHAR(64),
    ADD COLUMN tool_contract_hash VARCHAR(64),
    ADD COLUMN idempotency_key VARCHAR(100),
    ADD COLUMN decision_by UUID,
    ADD COLUMN decision_reason VARCHAR(500),
    ADD COLUMN decision_at TIMESTAMPTZ,
    ADD COLUMN execution_lease_until TIMESTAMPTZ,
    ADD COLUMN execution_attempts INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN execution_result JSONB,
    ADD COLUMN execution_failure VARCHAR(1000),
    ADD COLUMN executed_at TIMESTAMPTZ,
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE approval_task
    ADD CONSTRAINT fk_approval_project
        FOREIGN KEY (project_id) REFERENCES project (id),
    ADD CONSTRAINT fk_approval_requester
        FOREIGN KEY (requester_id) REFERENCES sys_user (id),
    ADD CONSTRAINT fk_approval_tool_definition
        FOREIGN KEY (tool_definition_id) REFERENCES tool_definition (id),
    ADD CONSTRAINT fk_approval_decision_user
        FOREIGN KEY (decision_by) REFERENCES sys_user (id),
    ADD CONSTRAINT ck_approval_status
        CHECK (status IN (
            'NOT_USED', 'PENDING', 'APPROVED', 'REJECTED', 'EXPIRED',
            'EXECUTING', 'EXECUTED', 'EXECUTION_FAILED'
        )),
    ADD CONSTRAINT ck_approval_execution_attempts
        CHECK (execution_attempts >= 0),
    ADD CONSTRAINT ck_approval_active_fields
        CHECK (
            status = 'NOT_USED'
            OR (
                project_id IS NOT NULL
                AND requester_id IS NOT NULL
                AND tool_definition_id IS NOT NULL
                AND tool_name IS NOT NULL
                AND request_arguments IS NOT NULL
                AND request_hash IS NOT NULL
                AND tool_contract_hash IS NOT NULL
                AND idempotency_key IS NOT NULL
                AND expires_at IS NOT NULL
            )
        );

CREATE UNIQUE INDEX uk_approval_idempotency
    ON approval_task (project_id, requester_id, tool_name, idempotency_key)
    WHERE status <> 'NOT_USED';

CREATE INDEX idx_approval_project_created
    ON approval_task (project_id, created_at DESC)
    WHERE status <> 'NOT_USED';

CREATE INDEX idx_approval_pending_expiry
    ON approval_task (expires_at)
    WHERE status IN ('PENDING', 'APPROVED', 'EXECUTION_FAILED');

-- 首个获批执行器使用该表模拟真实工单系统，并以审批任务唯一键实现下游幂等。
CREATE TABLE incident_ticket (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    source_approval_task_id UUID NOT NULL,
    title VARCHAR(200) NOT NULL,
    summary VARCHAR(2000) NOT NULL,
    service_name VARCHAR(100) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    created_by UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_incident_project FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT fk_incident_approval FOREIGN KEY (source_approval_task_id) REFERENCES approval_task (id),
    CONSTRAINT fk_incident_creator FOREIGN KEY (created_by) REFERENCES sys_user (id),
    CONSTRAINT uk_incident_source_approval UNIQUE (source_approval_task_id),
    CONSTRAINT ck_incident_status CHECK (status IN ('OPEN', 'RESOLVED', 'CLOSED'))
);

CREATE INDEX idx_incident_project_created
    ON incident_ticket (project_id, created_at DESC);
