-- OpsPilot 第二版阶段二：知识库混合检索与索引版本元数据。
--
-- pg_trgm 为中文短语、错误码、异常类名和配置键等无法可靠分词的内容提供
-- 子串检索索引。文档级版本字段用于确认某条证据由哪个向量模型和索引规则生成，
-- 避免模型或分块规则升级后把不兼容的向量静默混用。

CREATE EXTENSION IF NOT EXISTS pg_trgm;

ALTER TABLE kb_document
    ADD COLUMN embedding_model VARCHAR(200) NOT NULL DEFAULT 'legacy-unknown',
    ADD COLUMN embedding_version VARCHAR(100) NOT NULL DEFAULT 'legacy',
    ADD COLUMN index_version VARCHAR(100) NOT NULL DEFAULT 'knowledge-v1';

CREATE INDEX idx_kb_chunk_content_trgm
    ON kb_document_chunk USING gin (content gin_trgm_ops);

CREATE INDEX idx_kb_document_name_trgm
    ON kb_document USING gin (name gin_trgm_ops);

CREATE INDEX idx_kb_document_index_version
    ON kb_document (project_id, index_version, status);
