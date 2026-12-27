package com.example.opspilot.knowledge.embedding;

import com.example.opspilot.knowledge.config.KnowledgeProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 面向本地开发和自动化测试的确定性哈希向量实现。
 *
 * <p>该实现将 Unicode 字符及相邻字符组合映射到固定维度并执行 L2 归一化，能够验证完整入库流程，
 * 但不具备生产语义模型的理解能力。生产部署应切换到 {@code openai-compatible} 模式。</p>
 */
@Service
@ConditionalOnProperty(
        prefix = "opspilot.knowledge.embedding",
        name = "mode",
        havingValue = "hashing",
        matchIfMissing = true)
public class HashingDocumentEmbeddingService implements DocumentEmbeddingService {

    private final int dimensions;

    /**
     * 创建固定维度哈希向量服务。
     *
     * @param properties 知识库配置
     */
    public HashingDocumentEmbeddingService(KnowledgeProperties properties) {
        this.dimensions = properties.embedding().dimensions();
    }

    /**
     * 逐条生成确定性哈希向量。
     *
     * @param texts 待处理文本列表
     * @return 与输入顺序一致的归一化向量列表
     */
    @Override
    public List<float[]> embed(List<String> texts) {
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (String text : texts) {
            vectors.add(embedOne(text));
        }
        return List.copyOf(vectors);
    }

    /**
     * 返回数据库约定的向量维度。
     *
     * @return 固定向量维度
     */
    @Override
    public int dimensions() {
        return dimensions;
    }

    /**
     * 使用字符和二元字符组合构造一个归一化向量。
     *
     * @param text 单条文本
     * @return 固定维度向量
     */
    private float[] embedOne(String text) {
        float[] vector = new float[dimensions];
        int[] codePoints = text.codePoints().toArray();
        for (int index = 0; index < codePoints.length; index++) {
            addFeature(vector, mix(codePoints[index], 0x9E3779B9));
            if (index + 1 < codePoints.length) {
                addFeature(vector, mix(codePoints[index], codePoints[index + 1]));
            }
        }
        normalize(vector);
        return vector;
    }

    /**
     * 将一个哈希特征带符号地累加到向量槽位。
     *
     * @param vector 目标向量
     * @param hash 特征哈希值
     */
    private void addFeature(float[] vector, int hash) {
        int position = Math.floorMod(hash, dimensions);
        vector[position] += (hash & 1) == 0 ? 1.0F : -1.0F;
    }

    /**
     * 混合两个整数特征，减少相近字符集中落入相同槽位的概率。
     *
     * @param left 左侧特征
     * @param right 右侧特征
     * @return 混合后的 32 位哈希
     */
    private int mix(int left, int right) {
        int hash = left * 0x1F1F1F1F ^ right;
        hash ^= hash >>> 16;
        hash *= 0x7FEB352D;
        hash ^= hash >>> 15;
        hash *= 0x846CA68B;
        return hash ^ hash >>> 16;
    }

    /**
     * 对向量执行 L2 归一化，便于后续使用余弦距离比较。
     *
     * @param vector 待归一化向量
     */
    private void normalize(float[] vector) {
        double squareSum = 0;
        for (float value : vector) {
            squareSum += value * value;
        }
        if (squareSum == 0) {
            return;
        }
        float divisor = (float) Math.sqrt(squareSum);
        for (int index = 0; index < vector.length; index++) {
            vector[index] /= divisor;
        }
    }
}
