-- OpsPilot 第二版阶段三：故障工单外部交付状态和稳定引用。
-- 旧版本已经存在的本地工单会迁移为 LOCAL/DELIVERED，保持原审批结果和接口兼容。

ALTER TABLE incident_ticket
    ADD COLUMN delivery_mode VARCHAR(20) NOT NULL DEFAULT 'LOCAL',
    ADD COLUMN delivery_status VARCHAR(20) NOT NULL DEFAULT 'DELIVERED',
    ADD COLUMN external_system VARCHAR(30),
    ADD COLUMN external_project_key VARCHAR(300),
    ADD COLUMN external_ticket_id VARCHAR(100),
    ADD COLUMN external_ticket_key VARCHAR(100),
    ADD COLUMN external_ticket_url VARCHAR(1000),
    ADD COLUMN external_source_key VARCHAR(100),
    ADD COLUMN delivery_failure VARCHAR(1000),
    ADD COLUMN delivered_at TIMESTAMPTZ,
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

UPDATE incident_ticket
SET external_system = 'local',
    external_project_key = project_id::text,
    external_source_key = 'opspilot-approval-' || source_approval_task_id::text,
    delivered_at = created_at,
    updated_at = created_at
WHERE external_source_key IS NULL;

ALTER TABLE incident_ticket
    ALTER COLUMN external_system SET NOT NULL,
    ALTER COLUMN external_project_key SET NOT NULL,
    ALTER COLUMN external_source_key SET NOT NULL,
    ADD CONSTRAINT ck_incident_delivery_mode
        CHECK (delivery_mode IN ('LOCAL', 'GITLAB')),
    ADD CONSTRAINT ck_incident_delivery_status
        CHECK (delivery_status IN ('PENDING', 'DELIVERED', 'FAILED'));

-- 来源键在同一个外部系统和项目内唯一，便于审计恢复查询并防止配置错误复用标记。
CREATE UNIQUE INDEX uk_incident_external_source
    ON incident_ticket (external_system, external_project_key, external_source_key);

CREATE INDEX idx_incident_delivery_status_updated
    ON incident_ticket (delivery_status, updated_at DESC);
