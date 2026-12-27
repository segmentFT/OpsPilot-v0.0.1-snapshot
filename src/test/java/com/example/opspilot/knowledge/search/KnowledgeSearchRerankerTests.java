package com.example.opspilot.knowledge.search;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 知识库候选结果重排单元测试。
 */
class KnowledgeSearchRerankerTests {

    /**
     * 验证重排器会在保持相关性的同时减少同一文档重复片段的连续返回。
     */
    @Test
    void shouldPreferDiverseDocumentWhenSimilarityIsClose() {
        KnowledgeSearchReranker reranker = new KnowledgeSearchReranker();
        UUID documentA = UUID.randomUUID();
        UUID documentB = UUID.randomUUID();
        List<KnowledgeSearchCandidate> candidates = List.of(
                candidate(documentA, 0, 0.95D, new float[]{1F, 0F}),
                candidate(documentA, 1, 0.94D, new float[]{0.99F, 0.1F}),
                candidate(documentB, 0, 0.80D, new float[]{0F, 1F}));

        List<KnowledgeSearchCandidate> result = reranker.rerank(candidates, 2);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).documentId()).isEqualTo(documentA);
        assertThat(result.get(1).documentId()).isEqualTo(documentB);
    }

    /**
     * 验证混合检索 MMR 使用融合相关性排序，而不把向量余弦分数误作最终相关性。
     */
    @Test
    void shouldRankUsingHybridRelevanceScore() {
        KnowledgeSearchReranker reranker = new KnowledgeSearchReranker();
        KnowledgeSearchCandidate vectorPreferred = candidate(
                UUID.randomUUID(), 0, 0.98D, new float[]{1F, 0F});
        KnowledgeSearchCandidate hybridPreferred = new KnowledgeSearchCandidate(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null,
                "config.md", "text/markdown", 0, "配置项 JDBC_URL 与故障相关",
                // 融合分数明确高于纯向量候选，验证 MMR 使用融合相关性而不是原始相似度。
                0.65D, new float[]{0F, 1F}, 0.9D, 1.0D,
                List.of(KnowledgeRetrievalSource.KEYWORD, KnowledgeRetrievalSource.VECTOR),
                "test-model", "v1", "knowledge-v2");

        List<KnowledgeSearchCandidate> result = reranker.rerank(
                List.of(vectorPreferred, hybridPreferred), 1);

        assertThat(result).singleElement()
                .extracting(KnowledgeSearchCandidate::chunkId)
                .isEqualTo(hybridPreferred.chunkId());
    }

    /**
     * 创建带有最小元数据的重排测试候选。
     *
     * @param documentId 文档唯一标识
     * @param chunkIndex 文本块顺序
     * @param similarity 问题相似度
     * @param embedding 文本块向量
     * @return 测试候选
     */
    private KnowledgeSearchCandidate candidate(
            UUID documentId,
            int chunkIndex,
            double similarity,
            float[] embedding) {
        return new KnowledgeSearchCandidate(
                UUID.randomUUID(),
                documentId,
                UUID.randomUUID(),
                null,
                "runbook.md",
                "text/markdown",
                chunkIndex,
                "故障处理文本",
                similarity,
                embedding);
    }
}
