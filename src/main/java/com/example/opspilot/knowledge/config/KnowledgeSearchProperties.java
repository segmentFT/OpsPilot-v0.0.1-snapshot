package com.example.opspilot.knowledge.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 知识库语义检索的默认参数和边界配置。
 *
 * <p>请求可以覆盖默认的返回数量和相似度阈值，但不能突破这里定义的上限。
 * 将这些参数集中配置可以避免控制器、服务和文档分别维护不一致的检索规则。</p>
 *
 * @param defaultTopK 未指定返回数量时的默认结果数
 * @param maxTopK 单次检索允许返回的最大结果数
 * @param defaultSimilarityThreshold 未指定阈值时的默认余弦相似度阈值
 * @param candidateMultiplier 候选集相对于最终结果数的放大倍数
 * @param mode 检索模式，可选 {@code vector} 或 {@code hybrid}
 * @param maxKeywordTerms 单次问题最多提取的关键词数量
 * @param reciprocalRankConstant RRF 融合排序常数，用于降低不同召回通道原始分数尺度的影响
 * @param vectorWeight 向量召回在融合分数中的权重
 * @param keywordWeight 关键词召回在融合分数中的权重
 */
@ConfigurationProperties(prefix = "opspilot.knowledge.search")
public record KnowledgeSearchProperties(
        int defaultTopK,
        int maxTopK,
        double defaultSimilarityThreshold,
        int candidateMultiplier,
        String mode,
        int maxKeywordTerms,
        int reciprocalRankConstant,
        double vectorWeight,
        double keywordWeight) {

    /**
     * 校验检索配置，确保候选集和最终结果数始终处于可控范围。
     *
     * @throws IllegalArgumentException 配置值不符合约束时抛出
     */
    public KnowledgeSearchProperties {
        if (defaultTopK <= 0) {
            throw new IllegalArgumentException("知识库检索默认结果数必须大于 0");
        }
        if (maxTopK < defaultTopK) {
            throw new IllegalArgumentException("知识库检索最大结果数不能小于默认结果数");
        }
        if (maxTopK > 100) {
            throw new IllegalArgumentException("知识库检索最大结果数不能超过 100");
        }
        if (defaultSimilarityThreshold < 0 || defaultSimilarityThreshold > 1) {
            throw new IllegalArgumentException("知识库检索默认相似度阈值必须位于 0 到 1 之间");
        }
        if (candidateMultiplier < 1 || candidateMultiplier > 10) {
            throw new IllegalArgumentException("知识库检索候选集放大倍数必须位于 1 到 10 之间");
        }
        if (!"vector".equalsIgnoreCase(mode) && !"hybrid".equalsIgnoreCase(mode)) {
            throw new IllegalArgumentException("知识库检索模式只能是 vector 或 hybrid");
        }
        if (maxKeywordTerms < 1 || maxKeywordTerms > 32) {
            throw new IllegalArgumentException("知识库检索关键词数量上限必须位于 1 到 32 之间");
        }
        if (reciprocalRankConstant < 1 || reciprocalRankConstant > 1000) {
            throw new IllegalArgumentException("知识库 RRF 排名常数必须位于 1 到 1000 之间");
        }
        if (!Double.isFinite(vectorWeight) || vectorWeight <= 0D
                || !Double.isFinite(keywordWeight) || keywordWeight <= 0D) {
            throw new IllegalArgumentException("知识库混合检索权重必须是大于零的有限数");
        }
    }

    /**
     * 判断当前配置是否启用关键词和向量双通道召回。
     *
     * @return 使用混合检索时返回 {@code true}
     */
    public boolean hybridEnabled() {
        return "hybrid".equalsIgnoreCase(mode);
    }
}
