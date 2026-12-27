package com.example.opspilot.knowledge.web;

import com.example.opspilot.knowledge.search.KnowledgeSearchCandidate;

import java.util.UUID;
import java.util.List;
import com.example.opspilot.knowledge.search.KnowledgeRetrievalSource;

/**
 * 面向客户端返回的单条知识库检索命中结果。
 *
 * <p>响应包含可直接放入后续 Agent 上下文的文本和引用定位信息，
 * 但不会暴露向量、数据库 SQL 或内部文件存储键。</p>
 *
 * @param chunkId 文本块唯一标识
 * @param documentId 所属文档唯一标识
 * @param serviceId 关联服务唯一标识，可为空
 * @param documentName 文档名称
 * @param contentType 文档媒体类型
 * @param chunkIndex 文本块在文档中的零基顺序
 * @param content 命中的文本内容
 * @param similarity 与问题的余弦相似度
 * @param keywordScore 关键词覆盖率与长词权重归一化分数
 * @param relevanceScore 混合召回融合后的排序相关性分数
 * @param retrievalSources 实际命中的召回通道
 * @param embeddingModel 建立该证据向量时使用的模型
 * @param embeddingVersion 向量模型或部署配置版本
 * @param indexVersion 知识索引规则版本
 * @param citation 可展示给用户的引用位置
 */
public record KnowledgeSearchHitResponse(
        UUID chunkId,
        UUID documentId,
        UUID serviceId,
        String documentName,
        String contentType,
        int chunkIndex,
        String content,
        double similarity,
        double keywordScore,
        double relevanceScore,
        List<KnowledgeRetrievalSource> retrievalSources,
        String embeddingModel,
        String embeddingVersion,
        String indexVersion,
        String citation) {

    /**
     * 兼容第一版仅返回余弦相似度的响应构造方式。
     */
    public KnowledgeSearchHitResponse(
            UUID chunkId,
            UUID documentId,
            UUID serviceId,
            String documentName,
            String contentType,
            int chunkIndex,
            String content,
            double similarity,
            String citation) {
        this(chunkId, documentId, serviceId, documentName, contentType, chunkIndex, content,
                similarity, 0D, similarity, List.of(KnowledgeRetrievalSource.VECTOR),
                "legacy-unknown", "legacy", "knowledge-v1", citation);
    }

    /**
     * 将内部候选转换为安全的 API 响应。
     *
     * @param candidate 重排后的内部候选
     * @return 不包含内部向量的检索命中响应
     */
    public static KnowledgeSearchHitResponse from(KnowledgeSearchCandidate candidate) {
        return new KnowledgeSearchHitResponse(
                candidate.chunkId(),
                candidate.documentId(),
                candidate.serviceId(),
                candidate.documentName(),
                candidate.contentType(),
                candidate.chunkIndex(),
                candidate.content(),
                candidate.similarity(),
                candidate.keywordScore(),
                candidate.relevanceScore(),
                candidate.retrievalSources(),
                candidate.embeddingModel(),
                candidate.embeddingVersion(),
                candidate.indexVersion(),
                candidate.documentName() + "（第" + (candidate.chunkIndex() + 1) + "段）");
    }
}
