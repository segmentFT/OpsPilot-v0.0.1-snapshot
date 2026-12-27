package com.example.opspilot.knowledge.domain;

/**
 * 描述一批知识文本块建立索引时使用的模型与索引规则版本。
 *
 * <p>模型名称只说明向量由哪个模型生成；模型版本用于区分同名模型或部署配置的变化；
 * 索引版本用于标识分块、清洗、关键词索引和融合检索规则。三者随文档一起持久化，
 * 从而能够在模型升级后识别旧数据并安排重建，而不是把不同向量空间的数据混在一起。</p>
 *
 * @param embeddingModel 向量模型名称
 * @param embeddingVersion 向量模型或部署配置版本
 * @param indexVersion 知识索引规则版本
 */
public record KnowledgeIndexMetadata(
        String embeddingModel,
        String embeddingVersion,
        String indexVersion) {

    /**
     * 校验所有版本字段都可以安全写入数据库和返回给调用方。
     *
     * @throws IllegalArgumentException 任一字段为空或超过数据库长度限制时抛出
     */
    public KnowledgeIndexMetadata {
        embeddingModel = requireBounded(embeddingModel, 200, "向量模型名称");
        embeddingVersion = requireBounded(embeddingVersion, 100, "向量模型版本");
        indexVersion = requireBounded(indexVersion, 100, "知识索引版本");
    }

    /**
     * 去除字段两端空白并校验长度，避免在多个调用点重复维护约束。
     *
     * @param value 待校验文本
     * @param maxLength 数据库允许的最大长度
     * @param fieldName 面向开发者的字段名称
     * @return 去除两端空白后的文本
     */
    private static String requireBounded(String value, int maxLength, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + "不能为空");
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(fieldName + "不能超过 " + maxLength + " 个字符");
        }
        return normalized;
    }
}
