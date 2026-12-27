package com.example.opspilot.agent.web;

import com.example.opspilot.agent.domain.AgentQuery;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Agent 故障分析接口请求。
 *
 * @param query 用户描述的故障问题
 * @param serviceId 可选服务范围过滤条件
 * @param topK 可选知识库最终返回数量
 * @param similarityThreshold 可选知识库最低相似度
 * @param conversationId 可选已有会话标识；为空时创建新会话
 */
public record AgentExecuteRequest(
        @NotBlank(message = "Agent 问题不能为空")
        @Size(max = 100000, message = "Agent 问题长度不能超过 100000 个字符")
        String query,
        UUID serviceId,
        @Min(value = 1, message = "检索结果数必须大于 0")
        @Max(value = 100, message = "检索结果数不能超过 100")
        Integer topK,
        @DecimalMin(value = "0.0", message = "相似度阈值不能小于 0")
        @DecimalMax(value = "1.0", message = "相似度阈值不能大于 1")
        Double similarityThreshold,
        UUID conversationId) {

    /**
     * 保留步骤五原有四参数构造方式，便于内部调用方平滑升级到会话能力。
     *
     * @param query 用户问题
     * @param serviceId 服务范围过滤条件
     * @param topK 检索数量
     * @param similarityThreshold 相似度阈值
     */
    public AgentExecuteRequest(
            String query,
            UUID serviceId,
            Integer topK,
            Double similarityThreshold) {
        this(query, serviceId, topK, similarityThreshold, null);
    }

    /**
     * 规范化用户问题，避免首尾空白影响检索和回答。
     */
    public AgentExecuteRequest {
        if (query != null) {
            query = query.trim();
        }
    }

    /**
     * 将 Web 请求转换为应用层问题对象。
     *
     * @return 不依赖 Web 注解的 Agent 问题对象
     */
    public AgentQuery toQuery() {
        return new AgentQuery(query, serviceId, topK, similarityThreshold);
    }
}
