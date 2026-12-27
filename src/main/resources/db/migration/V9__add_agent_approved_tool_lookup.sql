-- 为 Agent 在审批通过后查找本人可执行任务增加联合索引。
-- 查询仍然会按状态和有效期过滤，索引只负责缩小项目、申请人和工具范围。

CREATE INDEX idx_approval_agent_lookup
    ON approval_task (project_id, requester_id, tool_name, request_hash, created_at DESC)
    WHERE status IN ('APPROVED', 'EXECUTION_FAILED', 'EXECUTED');
