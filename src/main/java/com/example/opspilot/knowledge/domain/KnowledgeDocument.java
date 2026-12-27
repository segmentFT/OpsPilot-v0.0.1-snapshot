package com.example.opspilot.knowledge.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 知识库文档元数据和当前处理结果。
 *
 * <p>该对象不包含原始文件内容和存储绝对路径，Web 层可以据此安全返回文档状态。</p>
 *
 * @param id 文档唯一标识
 * @param projectId 所属项目唯一标识
 * @param serviceId 可选的关联服务唯一标识
 * @param name 用户上传时的文件名
 * @param contentType 经过服务端识别后的规范媒体类型
 * @param status 当前导入状态
 * @param storageKey 原始文件在存储系统中的相对键
 * @param failureReason 可安全展示的失败原因摘要
 * @param fileSize 文件字节数
 * @param checksumSha256 文件内容的 SHA-256 摘要
 * @param createdBy 上传用户唯一标识
 * @param chunkCount 已写入的文本块数量
 * @param embeddingModel 建立当前文本块向量时使用的模型名称
 * @param embeddingVersion 向量模型或部署配置版本
 * @param indexVersion 清洗、分块和检索规则版本
 * @param createdAt 创建时间
 * @param updatedAt 最近更新时间
 * @param processedAt 处理完成或失败时间
 */
public record KnowledgeDocument(
        UUID id,
        UUID projectId,
        UUID serviceId,
        String name,
        String contentType,
        DocumentStatus status,
        String storageKey,
        String failureReason,
        long fileSize,
        String checksumSha256,
        UUID createdBy,
        int chunkCount,
        String embeddingModel,
        String embeddingVersion,
        String indexVersion,
        Instant createdAt,
        Instant updatedAt,
        Instant processedAt) {

    /**
     * 兼容第一版调用方创建尚未完成索引的文档。
     *
     * <p>文档进入 READY 状态时，仓储会使用实际配置覆盖这些占位版本。</p>
     */
    public KnowledgeDocument(
            UUID id,
            UUID projectId,
            UUID serviceId,
            String name,
            String contentType,
            DocumentStatus status,
            String storageKey,
            String failureReason,
            long fileSize,
            String checksumSha256,
            UUID createdBy,
            int chunkCount,
            Instant createdAt,
            Instant updatedAt,
            Instant processedAt) {
        this(id, projectId, serviceId, name, contentType, status, storageKey, failureReason,
                fileSize, checksumSha256, createdBy, chunkCount,
                "pending", "pending", "pending", createdAt, updatedAt, processedAt);
    }
}
