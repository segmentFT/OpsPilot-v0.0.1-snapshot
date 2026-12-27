package com.example.opspilot.knowledge.web;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import java.util.UUID;

/**
 * 知识库语义检索请求。
 *
 * @param query 用户问题或检索关键词
 * @param serviceId 可选服务唯一标识，用于限制检索范围
 * @param topK 返回的最终片段数量；为空时使用系统默认值
 * @param similarityThreshold 最低余弦相似度；为空时使用系统默认值
 */
public record KnowledgeSearchRequest(
        @NotBlank(message = "检索问题不能为空") String query,
        UUID serviceId,
        @Min(value = 1, message = "检索结果数必须大于 0")
        @Max(value = 100, message = "检索结果数不能超过 100")
        Integer topK,
        @DecimalMin(value = "0.0", message = "相似度阈值不能小于 0")
        @DecimalMax(value = "1.0", message = "相似度阈值不能大于 1")
        Double similarityThreshold) {

    /**
     * 规范化问题文本，去除首尾空白；具体默认值由服务层结合配置计算。
     */
    public KnowledgeSearchRequest {
        if (query != null) {
            query = query.trim();
        }
    }
}
