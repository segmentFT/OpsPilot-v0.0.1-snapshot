package com.example.opspilot.agent.domain;

import java.util.UUID;

/**
 * Agent 编排服务使用的标准化问题对象。
 *
 * @param query 用户提出的故障问题
 * @param serviceId 可选的服务范围过滤条件
 * @param topK 可选的知识库返回数量
 * @param similarityThreshold 可选的知识库最低相似度
 */
public record AgentQuery(
        String query,
        UUID serviceId,
        Integer topK,
        Double similarityThreshold) {

    /**
     * 创建问题对象时去除问题首尾空白，避免空白差异影响提示词和检索结果。
     */
    public AgentQuery {
        query = query == null ? null : query.trim();
    }
}
