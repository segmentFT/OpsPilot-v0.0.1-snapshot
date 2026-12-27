package com.example.opspilot.knowledge.search;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 使用加权倒数排名融合向量召回与关键词召回结果。
 *
 * <p>两个召回通道的原始分数含义不同：向量通道使用余弦相似度，关键词通道使用命中词权重。
 * RRF 只依赖各通道内排名，能够避免直接相加不同尺度的分数。最终分数按理论最大值归一化到
 * 0 到 1，便于后续 MMR 重排和接口展示。</p>
 */
@Component
public class HybridKnowledgeSearchFusion {

    /**
     * 融合两个已按各自相关性排序的候选列表。
     *
     * @param vectorCandidates 向量召回结果
     * @param keywordCandidates 关键词召回结果
     * @param resultLimit 融合后保留的最大候选数
     * @param reciprocalRankConstant RRF 排名平滑常数
     * @param vectorWeight 向量召回权重
     * @param keywordWeight 关键词召回权重
     * @return 按融合相关性降序排列的不可变候选列表
     */
    public List<KnowledgeSearchCandidate> fuse(
            List<KnowledgeSearchCandidate> vectorCandidates,
            List<KnowledgeSearchCandidate> keywordCandidates,
            int resultLimit,
            int reciprocalRankConstant,
            double vectorWeight,
            double keywordWeight) {
        Map<UUID, Accumulator> accumulated = new LinkedHashMap<>();
        accumulate(vectorCandidates, KnowledgeRetrievalSource.VECTOR,
                reciprocalRankConstant, vectorWeight, accumulated);
        accumulate(keywordCandidates, KnowledgeRetrievalSource.KEYWORD,
                reciprocalRankConstant, keywordWeight, accumulated);

        double maximum = (vectorWeight + keywordWeight) / (reciprocalRankConstant + 1D);
        return accumulated.values().stream()
                .map(value -> value.toCandidate(maximum))
                .sorted((left, right) -> {
                    int scoreOrder = Double.compare(right.relevanceScore(), left.relevanceScore());
                    return scoreOrder != 0 ? scoreOrder : left.chunkId().compareTo(right.chunkId());
                })
                .limit(Math.max(resultLimit, 0))
                .toList();
    }

    /**
     * 把单个召回通道的排名贡献写入文本块累加器。
     */
    private void accumulate(
            List<KnowledgeSearchCandidate> candidates,
            KnowledgeRetrievalSource source,
            int constant,
            double weight,
            Map<UUID, Accumulator> accumulated) {
        if (candidates == null) {
            return;
        }
        for (int index = 0; index < candidates.size(); index++) {
            KnowledgeSearchCandidate candidate = candidates.get(index);
            Accumulator accumulator = accumulated.computeIfAbsent(
                    candidate.chunkId(), ignored -> new Accumulator(candidate));
            accumulator.add(candidate, source, weight / (constant + index + 1D));
        }
    }

    /**
     * 保存同一文本块在不同召回通道中的分数和来源，最后生成一个统一候选。
     */
    private static final class Accumulator {

        private KnowledgeSearchCandidate base;
        private double similarity;
        private double keywordScore;
        private double reciprocalRankScore;
        private final EnumSet<KnowledgeRetrievalSource> sources =
                EnumSet.noneOf(KnowledgeRetrievalSource.class);

        private Accumulator(KnowledgeSearchCandidate base) {
            this.base = base;
        }

        private void add(
                KnowledgeSearchCandidate candidate,
                KnowledgeRetrievalSource source,
                double rankContribution) {
            if (source == KnowledgeRetrievalSource.VECTOR) {
                base = candidate;
                similarity = Math.max(similarity, candidate.similarity());
            } else {
                keywordScore = Math.max(keywordScore, candidate.keywordScore());
            }
            reciprocalRankScore += rankContribution;
            sources.add(source);
        }

        private KnowledgeSearchCandidate toCandidate(double maximumScore) {
            double normalizedScore = maximumScore <= 0D
                    ? 0D
                    : Math.min(1D, reciprocalRankScore / maximumScore);
            return new KnowledgeSearchCandidate(
                    base.chunkId(),
                    base.documentId(),
                    base.projectId(),
                    base.serviceId(),
                    base.documentName(),
                    base.contentType(),
                    base.chunkIndex(),
                    base.content(),
                    similarity,
                    base.embedding(),
                    keywordScore,
                    normalizedScore,
                    new ArrayList<>(sources),
                    base.embeddingModel(),
                    base.embeddingVersion(),
                    base.indexVersion());
        }
    }
}
