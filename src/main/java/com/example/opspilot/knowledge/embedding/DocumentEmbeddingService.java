package com.example.opspilot.knowledge.embedding;

import java.util.List;

/**
 * 将知识文本块批量转换为固定维度向量的服务抽象。
 */
public interface DocumentEmbeddingService {

    /**
     * 为一组文本生成顺序一致的向量。
     *
     * @param texts 待向量化文本列表
     * @return 与输入数量、顺序一一对应的向量列表
     */
    List<float[]> embed(List<String> texts);

    /**
     * 返回当前服务生成的固定向量维度。
     *
     * @return 向量维度
     */
    int dimensions();
}
