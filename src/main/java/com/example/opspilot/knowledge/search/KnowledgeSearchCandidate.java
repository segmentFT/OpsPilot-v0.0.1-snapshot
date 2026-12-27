package com.example.opspilot.knowledge.search;

import java.util.UUID;
import java.util.List;

/**
 * 从向量数据库返回的知识片段候选结果。
 *
 * <p>该对象包含重排所需的原始向量，但不会直接作为 Web 响应返回。
 * 将向量保留在检索模块内部，可以在不再次访问数据库的情况下完成多样性重排。</p>
 *
 * @param chunkId 文本块唯一标识
 * @param documentId 所属文档唯一标识
 * @param projectId 所属项目唯一标识
 * @param serviceId 关联服务唯一标识，可为空
 * @param documentName 文档展示名称
 * @param contentType 文档媒体类型
 * @param chunkIndex 文本块在文档中的零基顺序
 * @param content 文本块内容
 * @param similarity 与用户问题的余弦相似度；仅关键词命中时为零
 * @param embedding 文本块向量，仅供重排使用
 * @param keywordScore 关键词命中权重归一化分数
 * @param relevanceScore RRF 融合并归一化后的排序相关性分数
 * @param retrievalSources 该候选实际命中的召回通道
 * @param embeddingModel 建立文本块向量时使用的模型名称
 * @param embeddingVersion 向量模型或部署配置版本
 * @param indexVersion 知识索引规则版本
 */
public record KnowledgeSearchCandidate(
        UUID chunkId,
        UUID documentId,
        UUID projectId,
        UUID serviceId,
        String documentName,
        String contentType,
        int chunkIndex,
        String content,
        double similarity,
        float[] embedding,
        double keywordScore,
        double relevanceScore,
        List<KnowledgeRetrievalSource> retrievalSources,
        String embeddingModel,
        String embeddingVersion,
        String indexVersion) {

    /**
     * 兼容第一版仅包含向量相似度的候选构造方式。
     *
     * <p>旧调用方创建的候选被视为纯向量召回，相关性分数沿用余弦相似度。</p>
     */
    public KnowledgeSearchCandidate(
            UUID chunkId,
            UUID documentId,
            UUID projectId,
            UUID serviceId,
            String documentName,
            String contentType,
            int chunkIndex,
            String content,
            double similarity,
            float[] embedding) {
        this(chunkId, documentId, projectId, serviceId, documentName, contentType,
                chunkIndex, content, similarity, embedding, 0D, similarity,
                List.of(KnowledgeRetrievalSource.VECTOR), "legacy-unknown", "legacy", "knowledge-v1");
    }

    /**
     * 创建候选结果时复制向量，避免调用方修改仓储层返回的内部数组。
     *
     * @param chunkId 文本块唯一标识
     * @param documentId 所属文档唯一标识
     * @param projectId 所属项目唯一标识
     * @param serviceId 关联服务唯一标识，可为空
     * @param documentName 文档展示名称
     * @param contentType 文档媒体类型
     * @param chunkIndex 文本块在文档中的零基顺序
     * @param content 文本块内容
     * @param similarity 与用户问题的余弦相似度
     * @param embedding 文本块向量
     */
    public KnowledgeSearchCandidate {
        embedding = embedding == null ? null : embedding.clone();
        retrievalSources = retrievalSources == null ? List.of() : List.copyOf(retrievalSources);
        embeddingModel = embeddingModel == null ? "legacy-unknown" : embeddingModel;
        embeddingVersion = embeddingVersion == null ? "legacy" : embeddingVersion;
        indexVersion = indexVersion == null ? "knowledge-v1" : indexVersion;
    }

    /**
     * 获取候选文本块的向量副本。
     *
     * @return 向量副本；候选没有向量时返回 {@code null}
     */
    @Override
    public float[] embedding() {
        return embedding == null ? null : embedding.clone();
    }
}
