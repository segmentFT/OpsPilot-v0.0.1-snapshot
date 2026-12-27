-- OpsPilot 会话生命周期扩展：标题、归档和软删除。
-- 软删除保留历史消息，便于审计和后续保留策略处理；普通查询会排除已删除会话。

ALTER TABLE conversation
    ADD COLUMN title VARCHAR(200),
    ADD COLUMN archived_at TIMESTAMPTZ,
    ADD COLUMN deleted_at TIMESTAMPTZ;

CREATE INDEX idx_conversation_owner_project_active
    ON conversation (owner_id, project_id, updated_at DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_conversation_deleted_at
    ON conversation (deleted_at)
    WHERE deleted_at IS NOT NULL;
