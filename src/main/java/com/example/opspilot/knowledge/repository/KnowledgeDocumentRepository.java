package com.example.opspilot.knowledge.repository;

import com.example.opspilot.knowledge.domain.DocumentChunk;
import com.example.opspilot.knowledge.domain.KnowledgeDocument;
import com.example.opspilot.knowledge.domain.KnowledgeIndexMetadata;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 知识文档元数据、处理状态和向量文本块的持久化接口。
 */
public interface KnowledgeDocumentRepository {

    /**
     * 创建待处理文档元数据。
     *
     * @param document 已包含存储键和校验摘要的文档
     */
    void create(KnowledgeDocument document);

    /**
     * 按文档标识查询权威元数据。
     *
     * @param documentId 文档唯一标识
     * @return 文档存在时返回元数据
     */
    Optional<KnowledgeDocument> findById(UUID documentId);

    /**
     * 在项目边界内查询文档，防止跨项目读取。
     *
     * @param projectId 项目唯一标识
     * @param documentId 文档唯一标识
     * @return 文档存在且属于项目时返回元数据
     */
    Optional<KnowledgeDocument> findByProjectIdAndId(UUID projectId, UUID documentId);

    /**
     * 查询项目最近创建的知识文档。
     *
     * @param projectId 项目唯一标识
     * @param limit 最大返回数量
     * @return 按创建时间倒序排列的文档列表
     */
    List<KnowledgeDocument> findRecentByProjectId(UUID projectId, int limit);

    /**
     * 判断服务是否存在且属于指定项目。
     *
     * @param projectId 项目唯一标识
     * @param serviceId 服务唯一标识
     * @return 归属关系正确时返回 {@code true}
     */
    boolean serviceBelongsToProject(UUID projectId, UUID serviceId);

    /**
     * 原子领取一个待处理任务。
     *
     * <p>只有状态为 {@code PENDING} 的文档会进入 {@code PROCESSING}，因此重复消息只有一个消费者能够成功领取。</p>
     *
     * @param documentId 文档唯一标识
     * @return 成功领取时返回 {@code true}
     */
    boolean claimForProcessing(UUID documentId);

    /**
     * 将失败任务重新置为待处理状态。
     *
     * @param documentId 文档唯一标识
     * @return 原状态为失败且重置成功时返回 {@code true}
     */
    boolean resetFailedForRetry(UUID documentId);

    /**
     * 将已经就绪或失败的文档置为待处理，以当前向量模型与索引规则重建文本块。
     *
     * <p>原有向量行会保留到新批次事务性替换；由于文档离开 READY 状态，查询不会把旧索引
     * 与新版本混合返回。重建失败时文档保持 FAILED，调用方可以再次发起重建。</p>
     *
     * @param documentId 文档唯一标识
     * @return 原状态为 READY 或 FAILED 且更新成功时返回 {@code true}
     */
    boolean resetForReindex(UUID documentId);

    /**
     * 在单个事务中替换文本块并把文档标记为就绪。
     *
     * @param documentId 文档唯一标识
     * @param chunks 已生成向量的完整文本块列表
     * @param indexMetadata 建立本批索引时使用的模型与规则版本
     */
    void replaceChunksAndMarkReady(
            UUID documentId,
            List<DocumentChunk> chunks,
            KnowledgeIndexMetadata indexMetadata);

    /**
     * 将尚未就绪的文档标记为失败。
     *
     * @param documentId 文档唯一标识
     * @param safeFailureReason 可向项目成员展示的安全失败摘要
     */
    void markFailed(UUID documentId, String safeFailureReason);
}
