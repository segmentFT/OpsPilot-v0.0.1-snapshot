-- OpsPilot 第二版阶段四：持久化 Agent 评测历史和发布质量门禁结果。
-- 常用筛选字段单独建列，完整报告使用 JSONB 保存，以便后续扩展指标而不反复修改表结构。

CREATE TABLE agent_evaluation_run (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    dataset_version VARCHAR(100) NOT NULL,
    category_filter VARCHAR(50),
    fail_fast BOOLEAN NOT NULL DEFAULT FALSE,
    gate_status VARCHAR(20) NOT NULL,
    baseline_run_id UUID,
    evaluated_case_count INTEGER NOT NULL,
    passed_case_count INTEGER NOT NULL,
    error_case_count INTEGER NOT NULL,
    pass_rate DOUBLE PRECISION NOT NULL,
    started_at TIMESTAMPTZ NOT NULL,
    finished_at TIMESTAMPTZ NOT NULL,
    report_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_agent_evaluation_project
        FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT fk_agent_evaluation_baseline
        FOREIGN KEY (baseline_run_id) REFERENCES agent_evaluation_run (id),
    CONSTRAINT ck_agent_evaluation_gate_status
        CHECK (gate_status IN ('PASSED', 'FAILED')),
    CONSTRAINT ck_agent_evaluation_counts
        CHECK (
            evaluated_case_count > 0
            AND passed_case_count >= 0
            AND error_case_count >= 0
            AND passed_case_count <= evaluated_case_count
            AND error_case_count <= evaluated_case_count
        ),
    CONSTRAINT ck_agent_evaluation_pass_rate
        CHECK (pass_rate >= 0.0 AND pass_rate <= 1.0),
    CONSTRAINT ck_agent_evaluation_time
        CHECK (finished_at >= started_at)
);

CREATE INDEX idx_agent_evaluation_project_finished
    ON agent_evaluation_run (project_id, finished_at DESC);

CREATE INDEX idx_agent_evaluation_baseline_lookup
    ON agent_evaluation_run (
        project_id,
        dataset_version,
        category_filter,
        finished_at DESC
    )
    WHERE gate_status = 'PASSED';
