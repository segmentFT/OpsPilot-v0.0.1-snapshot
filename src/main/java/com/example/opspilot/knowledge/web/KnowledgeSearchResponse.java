package com.example.opspilot.knowledge.web;

import com.example.opspilot.knowledge.search.KnowledgeSearchCandidate;

import java.util.List;

/**
 * 知识库语义检索接口响应。
 *
 * @param query 服务端实际执行的检索问题
 * @param topK 最终结果数量上限
 * @param similarityThreshold 实际使用的最低相似度
 * @param retrievalMode 实际执行的检索模式；向量服务降级时为 {@code hybrid_keyword_fallback}
 * @param keywordTerms 服务端从问题中提取并用于关键词召回的有限词项
 * @param vectorCandidateCount 向量通道进入融合前的候选数量
 * @param keywordCandidateCount 关键词通道进入融合前的候选数量
 * @param hits 重排后的命中结果和引用
 */
public record KnowledgeSearchResponse(
        String query,
        int topK,
        double similarityThreshold,
        String retrievalMode,
        List<String> keywordTerms,
        int vectorCandidateCount,
        int keywordCandidateCount,
        List<KnowledgeSearchHitResponse> hits) {

    /**
     * 兼容第一版仅包含向量检索结果的响应构造方式。
     */
    public KnowledgeSearchResponse(
            String query,
            int topK,
            double similarityThreshold,
            List<KnowledgeSearchHitResponse> hits) {
        this(query, topK, similarityThreshold, "vector", List.of(),
                hits == null ? 0 : hits.size(), 0, hits == null ? List.of() : List.copyOf(hits));
    }

    /**
     * 创建不可修改的检索响应。
     *
     * @param query 实际检索问题
     * @param topK 结果数量上限
     * @param similarityThreshold 最低相似度
     * @param retrievalMode 实际检索模式
     * @param keywordTerms 参与关键词召回的词项
     * @param vectorCandidateCount 向量候选数量
     * @param keywordCandidateCount 关键词候选数量
     * @param candidates 重排后的候选结果
     * @return 面向 API 的检索响应
     */
    public static KnowledgeSearchResponse from(
            String query,
            int topK,
            double similarityThreshold,
            String retrievalMode,
            List<String> keywordTerms,
            int vectorCandidateCount,
            int keywordCandidateCount,
            List<KnowledgeSearchCandidate> candidates) {
        return new KnowledgeSearchResponse(
                query,
                topK,
                similarityThreshold,
                retrievalMode,
                keywordTerms == null ? List.of() : List.copyOf(keywordTerms),
                vectorCandidateCount,
                keywordCandidateCount,
                candidates.stream().map(KnowledgeSearchHitResponse::from).toList());
    }
}
