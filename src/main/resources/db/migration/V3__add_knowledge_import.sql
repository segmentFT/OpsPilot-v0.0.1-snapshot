-- OpsPilot 实现步骤三：知识库导入流程。
-- 补充文件校验、处理进度、审计归属字段，并为向量相似度检索建立 HNSW 索引。

ALTER TABLE kb_document
    ADD COLUMN file_size BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN checksum_sha256 CHAR(64) NOT NULL DEFAULT repeat('0', 64),
    ADD COLUMN created_by UUID,
    ADD COLUMN chunk_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN processed_at TIMESTAMPTZ,
    ADD CONSTRAINT fk_kb_document_creator FOREIGN KEY (created_by) REFERENCES sys_user (id),
    ADD CONSTRAINT ck_kb_document_file_size CHECK (file_size >= 0),
    ADD CONSTRAINT ck_kb_document_chunk_count CHECK (chunk_count >= 0);

CREATE INDEX idx_kb_document_project_created
    ON kb_document (project_id, created_at DESC);

CREATE INDEX idx_kb_chunk_embedding_hnsw
    ON kb_document_chunk USING hnsw (embedding vector_cosine_ops);
