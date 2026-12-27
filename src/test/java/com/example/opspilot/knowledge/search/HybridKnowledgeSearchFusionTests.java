package com.example.opspilot.knowledge.search;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 混合检索 RRF 融合组件单元测试。
 */
class HybridKnowledgeSearchFusionTests {

    /**
     * 验证同时被向量和关键词召回的文本块会合并来源并排在单通道结果之前。
     */
    @Test
    void shouldPreferCandidateFoundByBothChannels() {
        HybridKnowledgeSearchFusion fusion = new HybridKnowledgeSearchFusion();
        KnowledgeSearchCandidate sharedVector = candidate(UUID.randomUUID(), 0.88D, 0D,
                List.of(KnowledgeRetrievalSource.VECTOR));
        KnowledgeSearchCandidate vectorOnly = candidate(UUID.randomUUID(), 0.95D, 0D,
                List.of(KnowledgeRetrievalSource.VECTOR));
        KnowledgeSearchCandidate sharedKeyword = keywordCandidate(sharedVector.chunkId(), 0.90D);

        List<KnowledgeSearchCandidate> result = fusion.fuse(
                List.of(vectorOnly, sharedVector),
                List.of(sharedKeyword),
                3,
                60,
                1D,
                1D);

        assertThat(result.getFirst().chunkId()).isEqualTo(sharedVector.chunkId());
        assertThat(result.getFirst().retrievalSources())
                .containsExactlyInAnyOrder(KnowledgeRetrievalSource.VECTOR, KnowledgeRetrievalSource.KEYWORD);
        assertThat(result.getFirst().relevanceScore()).isBetween(0D, 1D);
    }

    /** 创建向量召回候选。 */
    private KnowledgeSearchCandidate candidate(
            UUID chunkId,
            double similarity,
            double keywordScore,
            List<KnowledgeRetrievalSource> sources) {
        return new KnowledgeSearchCandidate(
                chunkId, UUID.randomUUID(), UUID.randomUUID(), null,
                "runbook.md", "text/markdown", 0, "连接池耗尽故障处理",
                similarity, new float[]{1F, 0F}, keywordScore,
                Math.max(similarity, keywordScore), sources,
                "test-model", "v1", "knowledge-v2");
    }

    /** 创建与向量候选标识相同的关键词召回候选。 */
    private KnowledgeSearchCandidate keywordCandidate(UUID chunkId, double keywordScore) {
        return candidate(chunkId, 0D, keywordScore, List.of(KnowledgeRetrievalSource.KEYWORD));
    }
}
