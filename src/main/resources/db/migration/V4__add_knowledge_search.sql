-- OpsPilot 实现步骤四：知识库 RAG 检索支持。
-- 项目和服务条件在向量排序前就被数据库过滤，减少候选文本块扫描范围。

CREATE INDEX idx_kb_document_search_scope
    ON kb_document (project_id, service_id, status, id);

CREATE INDEX idx_kb_chunk_ready_document
    ON kb_document_chunk (document_id, chunk_index);
