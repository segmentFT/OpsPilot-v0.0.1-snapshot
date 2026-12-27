-- OpsPilot 审计查询扩展：保存可选项目范围并建立筛选索引。

ALTER TABLE audit_event
    ADD COLUMN project_id UUID;

ALTER TABLE audit_event
    ADD CONSTRAINT fk_audit_project
        FOREIGN KEY (project_id) REFERENCES project (id);

CREATE INDEX idx_audit_project_created
    ON audit_event (project_id, created_at DESC);

CREATE INDEX idx_audit_resource_type_created
    ON audit_event (resource_type, created_at DESC);
