-- OpsPilot 实现步骤二：认证与权限控制数据库结构。
-- 系统管理员角色用于管理用户和跨项目操作；项目角色用于实时计算项目、工具和审批权限。

INSERT INTO sys_role (id, code, name)
VALUES
    (gen_random_uuid(), 'ADMIN', '管理员'),
    (gen_random_uuid(), 'DEVELOPER', '开发者'),
    (gen_random_uuid(), 'VIEWER', '访客')
ON CONFLICT (code) DO UPDATE SET name = EXCLUDED.name;

CREATE TABLE user_system_role (
    user_id UUID NOT NULL,
    role_code VARCHAR(50) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, role_code),
    CONSTRAINT fk_system_role_user FOREIGN KEY (user_id) REFERENCES sys_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_system_role_role FOREIGN KEY (role_code) REFERENCES sys_role (code),
    CONSTRAINT ck_system_role_admin_only CHECK (role_code = 'ADMIN')
);

-- 每名用户在同一项目中只能拥有一个角色，避免多角色叠加造成权限语义不清。
ALTER TABLE user_project_permission
    ADD CONSTRAINT uk_user_project_permission UNIQUE (user_id, project_id);

CREATE INDEX idx_system_role_user ON user_system_role (user_id);
CREATE INDEX idx_project_permission_project ON user_project_permission (project_id, role_code);
