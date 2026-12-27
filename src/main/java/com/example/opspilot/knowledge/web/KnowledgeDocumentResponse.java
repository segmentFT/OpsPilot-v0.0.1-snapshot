package com.example.opspilot.knowledge.web;

import com.example.opspilot.knowledge.domain.DocumentStatus;
import com.example.opspilot.knowledge.domain.KnowledgeDocument;

import java.time.Instant;
import java.util.UUID;

/**
 * 面向 API 客户端的知识文档状态响应。
 *
 * <p>响应刻意省略内部存储键，避免暴露服务器目录或对象存储结构。</p>
 *
 * @param id 文档唯一标识
 * @param projectId 所属项目唯一标识
 * @param serviceId 可选关联服务唯一标识
 * @param name 原始文件名
 * @param contentType 服务端识别的媒体类型
 * @param status 当前导入状态
 * @param failureReason 可安全展示的失败摘要
 * @param fileSize 文件字节数
 * @param checksumSha256 文件 SHA-256 摘要
 * @param chunkCount 已建立索引的文本块数量
 * @param embeddingModel 当前文档向量使用的模型名称
 * @param embeddingVersion 当前文档向量模型或部署配置版本
 * @param indexVersion 当前文档使用的知识索引规则版本
 * @param createdAt 创建时间
 * @param updatedAt 最近更新时间
 * @param processedAt 处理结束时间
 */
public record KnowledgeDocumentResponse(
        UUID id,
        UUID projectId,
        UUID serviceId,
        String name,
        String contentType,
        DocumentStatus status,
        String failureReason,
        long fileSize,
        String checksumSha256,
        int chunkCount,
        String embeddingModel,
        String embeddingVersion,
        String indexVersion,
        Instant createdAt,
        Instant updatedAt,
        Instant processedAt) {

    /**
     * 将领域文档转换为安全 API 响应。
     *
     * @param document 知识文档领域对象
     * @return 不包含内部存储键的响应
     */
    public static KnowledgeDocumentResponse from(KnowledgeDocument document) {
        return new KnowledgeDocumentResponse(
                document.id(),
                document.projectId(),
                document.serviceId(),
                document.name(),
                document.contentType(),
                document.status(),
                document.failureReason(),
                document.fileSize(),
                document.checksumSha256(),
                document.chunkCount(),
                document.embeddingModel(),
                document.embeddingVersion(),
                document.indexVersion(),
                document.createdAt(),
                document.updatedAt(),
                document.processedAt());
    }
}
