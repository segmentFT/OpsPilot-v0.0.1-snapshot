-- OpsPilot 第二阶段初始数据库结构。
-- 本迁移只建立稳定的核心边界，不提前实现登录、知识切分或 Agent 编排业务。

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE project (
    id UUID PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_project_name UNIQUE (name),
    CONSTRAINT ck_project_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE TABLE service (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    name VARCHAR(100) NOT NULL,
    environment VARCHAR(30) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_service_project FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT uk_service_scope UNIQUE (project_id, name, environment)
);

CREATE TABLE sys_user (
    id UUID PRIMARY KEY,
    username VARCHAR(64) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sys_user_username UNIQUE (username),
    CONSTRAINT ck_sys_user_status CHECK (status IN ('ACTIVE', 'DISABLED'))
);

CREATE TABLE sys_role (
    id UUID PRIMARY KEY,
    code VARCHAR(50) NOT NULL,
    name VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sys_role_code UNIQUE (code)
);

CREATE TABLE user_project_permission (
    user_id UUID NOT NULL,
    project_id UUID NOT NULL,
    role_code VARCHAR(50) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, project_id, role_code),
    CONSTRAINT fk_permission_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    CONSTRAINT fk_permission_project FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT fk_permission_role FOREIGN KEY (role_code) REFERENCES sys_role (code)
);

CREATE TABLE kb_document (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    service_id UUID,
    name VARCHAR(255) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    storage_key VARCHAR(512) NOT NULL,
    failure_reason VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_kb_document_project FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT fk_kb_document_service FOREIGN KEY (service_id) REFERENCES service (id),
    CONSTRAINT ck_kb_document_status CHECK (status IN ('PENDING', 'PROCESSING', 'READY', 'FAILED'))
);

CREATE TABLE kb_document_chunk (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL,
    chunk_index INTEGER NOT NULL,
    content TEXT NOT NULL,
    embedding vector(1536),
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_kb_chunk_document FOREIGN KEY (document_id) REFERENCES kb_document (id) ON DELETE CASCADE,
    CONSTRAINT uk_kb_chunk_index UNIQUE (document_id, chunk_index),
    CONSTRAINT ck_kb_chunk_index CHECK (chunk_index >= 0)
);

CREATE TABLE conversation (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL,
    project_id UUID NOT NULL,
    service_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_conversation_owner FOREIGN KEY (owner_id) REFERENCES sys_user (id),
    CONSTRAINT fk_conversation_project FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT fk_conversation_service FOREIGN KEY (service_id) REFERENCES service (id)
);

CREATE TABLE conversation_message (
    id UUID PRIMARY KEY,
    conversation_id UUID NOT NULL,
    role VARCHAR(20) NOT NULL,
    content TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_message_conversation FOREIGN KEY (conversation_id) REFERENCES conversation (id) ON DELETE CASCADE,
    CONSTRAINT ck_message_role CHECK (role IN ('SYSTEM', 'USER', 'ASSISTANT', 'TOOL'))
);

CREATE TABLE tool_call_log (
    id UUID PRIMARY KEY,
    conversation_id UUID,
    tool_name VARCHAR(100) NOT NULL,
    request_summary TEXT,
    status VARCHAR(20) NOT NULL,
    latency_ms BIGINT,
    error_message VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_tool_call_conversation FOREIGN KEY (conversation_id) REFERENCES conversation (id),
    CONSTRAINT ck_tool_call_status CHECK (status IN ('STARTED', 'SUCCEEDED', 'FAILED', 'TIMEOUT', 'DENIED'))
);

CREATE TABLE audit_event (
    id UUID PRIMARY KEY,
    actor_id UUID,
    action VARCHAR(100) NOT NULL,
    resource_type VARCHAR(100) NOT NULL,
    resource_id VARCHAR(100),
    detail_summary TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_audit_actor FOREIGN KEY (actor_id) REFERENCES sys_user (id)
);

CREATE TABLE approval_task (
    id UUID PRIMARY KEY,
    status VARCHAR(20) NOT NULL DEFAULT 'NOT_USED',
    request_summary TEXT NOT NULL,
    expires_at TIMESTAMPTZ,
    approved_by UUID,
    approved_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_approval_approver FOREIGN KEY (approved_by) REFERENCES sys_user (id),
    CONSTRAINT ck_approval_status CHECK (status IN ('NOT_USED', 'PENDING', 'APPROVED', 'REJECTED', 'EXPIRED', 'EXECUTED'))
);

CREATE INDEX idx_service_project ON service (project_id);
CREATE INDEX idx_document_project_status ON kb_document (project_id, status);
CREATE INDEX idx_chunk_document ON kb_document_chunk (document_id);
CREATE INDEX idx_conversation_owner_created ON conversation (owner_id, created_at DESC);
CREATE INDEX idx_message_conversation_created ON conversation_message (conversation_id, created_at);
CREATE INDEX idx_tool_call_created ON tool_call_log (created_at DESC);
CREATE INDEX idx_audit_actor_created ON audit_event (actor_id, created_at DESC);
