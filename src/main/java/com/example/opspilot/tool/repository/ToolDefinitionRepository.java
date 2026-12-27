package com.example.opspilot.tool.repository;

import com.example.opspilot.tool.domain.ToolDefinition;

import java.util.List;
import java.util.Optional;

/**
 * 工具定义的持久化接口。
 *
 * <p>仓储只负责工具元数据的保存和查询，不负责权限判断、JSON Schema 校验或工具实际执行。
 * 这样可以让数据库访问和工具注册业务保持独立。</p>
 */
public interface ToolDefinitionRepository {

    /**
     * 按工具稳定名称查询定义。
     *
     * @param name 工具稳定名称
     * @return 工具存在时返回定义
     */
    Optional<ToolDefinition> findByName(String name);

    /**
     * 查询全部工具定义。
     *
     * @return 按工具名称排序的定义列表
     */
    List<ToolDefinition> findAll();

    /**
     * 查询当前启用的工具定义。
     *
     * @return 按工具名称排序的启用工具列表
     */
    List<ToolDefinition> findEnabled();

    /**
     * 插入或更新一个工具定义。
     *
     * <p>工具名称是业务唯一键，重复注册会更新元数据而不会创建第二条定义。</p>
     *
     * @param definition 待保存的工具定义
     */
    void save(ToolDefinition definition);
}
