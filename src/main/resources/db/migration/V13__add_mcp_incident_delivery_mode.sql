-- OpsPilot 第二版阶段三补充：允许通过受控 MCP 工具交付故障工单。
-- 只扩展交付模式枚举，不修改已有 GitLab 或本地工单数据。

ALTER TABLE incident_ticket
    DROP CONSTRAINT ck_incident_delivery_mode;

ALTER TABLE incident_ticket
    ADD CONSTRAINT ck_incident_delivery_mode
        CHECK (delivery_mode IN ('LOCAL', 'GITLAB', 'MCP'));
