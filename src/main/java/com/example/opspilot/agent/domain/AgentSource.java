package com.example.opspilot.agent.domain;

import com.example.opspilot.knowledge.search.KnowledgeRetrievalSource;
import com.example.opspilot.knowledge.web.KnowledgeSearchHitResponse;

import java.util.List;
import java.util.UUID;

/**
 * Agent 回答使用的知识库证据来源。
 *
 * <p>该对象只包含可向客户端展示的引用信息，不包含内部向量、存储路径或数据库细节。</p>
 *
 * @param chunkId 命中文本块唯一标识
 * @param documentId 来源文档唯一标识
 * @param documentName 来源文档名称
 * @param chunkIndex 文本块在文档中的零基顺序
 * @param content 证据文本
 * @param similarity 与问题的向量余弦相似度
 * @param relevanceScore 融合召回后的最终相关性分数
 * @param retrievalSources 实际召回该证据的通道
 * @param embeddingModel 建立该证据向量时使用的模型标识
 * @param embeddingVersion 向量模型或部署配置版本
 * @param indexVersion 知识索引规则版本
 * @param citation 面向用户展示的引用位置
 */
public record AgentSource(
        UUID chunkId,
        UUID documentId,
        String documentName,
        int chunkIndex,
        String content,
        double similarity,
        double relevanceScore,
        List<KnowledgeRetrievalSource> retrievalSources,
        String embeddingModel,
        String embeddingVersion,
        String indexVersion,
        String citation) {

    /**
     * 固化检索来源列表，避免调用方后续修改 Agent 响应中的证据来源集合。
     */
    public AgentSource {
        retrievalSources = retrievalSources == null ? List.of() : List.copyOf(retrievalSources);
    }

    /**
     * 兼容第一版只传递单一相似度分数的构造方式。
     */
    public AgentSource(
            UUID chunkId,
            UUID documentId,
            String documentName,
            int chunkIndex,
            String content,
            double similarity,
            String citation) {
        this(chunkId, documentId, documentName, chunkIndex, content, similarity, similarity,
                List.of(KnowledgeRetrievalSource.VECTOR),
                "legacy-unknown", "legacy", "knowledge-v1", citation);
    }

    /**
     * 将步骤四的检索响应转换为 Agent 内部证据对象。
     *
     * @param hit 知识库检索命中
     * @return Agent 可用于提示词和响应的证据对象
     */
    public static AgentSource from(KnowledgeSearchHitResponse hit) {
        return new AgentSource(
                hit.chunkId(),
                hit.documentId(),
                hit.documentName(),
                hit.chunkIndex(),
                hit.content(),
                hit.similarity(),
                hit.relevanceScore(),
                hit.retrievalSources(),
                hit.embeddingModel(),
                hit.embeddingVersion(),
                hit.indexVersion(),
                hit.citation());
    }
}
