package com.example.opspilot.knowledge.search;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 对混合召回候选结果执行最大边际相关性（MMR）重排。
 *
 * <p>单纯按相似度排序容易返回同一文档中连续且高度重复的文本块。
 * MMR 在保持问题相关性的同时惩罚与已经选中片段过于相似的候选，从而提高引用来源的覆盖度。</p>
 */
@Component
public class KnowledgeSearchReranker {

    /** 相似度与多样性在最终评分中的权重。 */
    private static final double RELEVANCE_WEIGHT = 0.75D;

    /**
     * 选择最终返回的知识片段。
     *
     * @param candidates 已按照数据库相似度筛选的候选结果
     * @param topK 最终返回数量
     * @return 经过 MMR 重排且不包含重复文本块的结果
     */
    public List<KnowledgeSearchCandidate> rerank(
            List<KnowledgeSearchCandidate> candidates,
            int topK) {
        if (candidates == null || candidates.isEmpty() || topK <= 0) {
            return List.of();
        }
        List<KnowledgeSearchCandidate> remaining = new ArrayList<>(candidates);
        remaining.sort(Comparator.comparingDouble(KnowledgeSearchCandidate::relevanceScore).reversed());
        List<KnowledgeSearchCandidate> selected = new ArrayList<>(Math.min(topK, remaining.size()));
        Set<UUID> selectedChunkIds = new HashSet<>();
        while (selected.size() < topK && !remaining.isEmpty()) {
            KnowledgeSearchCandidate best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (KnowledgeSearchCandidate candidate : remaining) {
                if (selectedChunkIds.contains(candidate.chunkId())) {
                    continue;
                }
                double score = mmrScore(candidate, selected);
                if (best == null || score > bestScore) {
                    best = candidate;
                    bestScore = score;
                }
            }
            if (best == null) {
                break;
            }
            selected.add(best);
            selectedChunkIds.add(best.chunkId());
            remaining.remove(best);
        }
        return List.copyOf(selected);
    }

    /**
     * 计算单个候选的最大边际相关性得分。
     *
     * @param candidate 待评估候选
     * @param selected 已选候选
     * @return MMR 得分
     */
    private double mmrScore(
            KnowledgeSearchCandidate candidate,
            List<KnowledgeSearchCandidate> selected) {
        double redundancy = selected.stream()
                .mapToDouble(previous -> cosineSimilarity(candidate.embedding(), previous.embedding()))
                .max()
                .orElse(0D);
        return RELEVANCE_WEIGHT * candidate.relevanceScore()
                - (1D - RELEVANCE_WEIGHT) * redundancy;
    }

    /**
     * 计算两个文本块向量的余弦相似度。
     *
     * <p>向量缺失、维度不一致或长度为零时返回零，避免单条异常候选导致整个检索失败。</p>
     *
     * @param left 左侧向量
     * @param right 右侧向量
     * @return 余弦相似度
     */
    private double cosineSimilarity(float[] left, float[] right) {
        if (left == null || right == null || left.length == 0 || left.length != right.length) {
            return 0D;
        }
        double dotProduct = 0D;
        double leftSquareSum = 0D;
        double rightSquareSum = 0D;
        for (int index = 0; index < left.length; index++) {
            dotProduct += (double) left[index] * right[index];
            leftSquareSum += (double) left[index] * left[index];
            rightSquareSum += (double) right[index] * right[index];
        }
        if (leftSquareSum == 0D || rightSquareSum == 0D) {
            return 0D;
        }
        return dotProduct / Math.sqrt(leftSquareSum * rightSquareSum);
    }
}
