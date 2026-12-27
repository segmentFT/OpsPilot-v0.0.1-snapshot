package com.example.opspilot.tool.repository;

import com.example.opspilot.tool.domain.ToolCallLog;

import java.util.List;
import java.util.UUID;

/**
 * 工具调用日志持久化接口。
 *
 * <p>日志只支持追加和状态收敛更新，查询接口限制在管理员审计场景。</p>
 */
public interface ToolCallLogRepository {

    /**
     * 创建一条调用开始日志。
     *
     * @param log 待保存日志
     */
    void create(ToolCallLog log);

    /**
     * 更新调用完成状态。
     *
     * @param id 日志标识
     * @param status 新状态
     * @param latencyMillis 调用耗时
     * @param errorMessage 安全错误摘要
     */
    void finish(UUID id, String status, long latencyMillis, String errorMessage);

    /**
     * 查询最近工具调用日志。
     *
     * @param toolName 可选工具名称
     * @param status 可选状态
     * @param limit 最大返回数量
     * @return 按创建时间倒序排列的日志
     */
    List<ToolCallLog> findRecent(String toolName, String status, int limit);

    /**
     * 按工具、状态和 traceId 查询最近调用日志。
     *
     * @param toolName 可选工具名称
     * @param status 可选状态
     * @param traceId 可选 OpenTelemetry 链路标识
     * @param limit 最大返回数量
     * @return 按创建时间倒序排列的日志
     */
    default List<ToolCallLog> findRecent(
            String toolName,
            String status,
            String traceId,
            int limit) {
        return findRecent(toolName, status, limit);
    }
}
