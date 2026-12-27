package com.example.opspilot.knowledge.domain;

import java.util.UUID;

/**
 * 等待写入向量索引的知识文档文本块。
 *
 * @param id 文本块唯一标识
 * @param documentId 所属文档唯一标识
 * @param chunkIndex 文本块在文档中的零基顺序
 * @param content 清洗并切分后的文本
 * @param embedding 与文本对应的固定维度向量
 * @param metadataJson 用于后续过滤和引用展示的 JSON 元数据
 */
public record DocumentChunk(
        UUID id,
        UUID documentId,
        int chunkIndex,
        String content,
        float[] embedding,
        String metadataJson) {
}
