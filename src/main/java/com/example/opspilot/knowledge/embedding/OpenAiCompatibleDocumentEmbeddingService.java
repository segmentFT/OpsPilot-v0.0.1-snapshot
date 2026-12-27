package com.example.opspilot.knowledge.embedding;

import com.example.opspilot.knowledge.config.KnowledgeProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 通过 OpenAI 兼容的 {@code /embeddings} 接口生成生产语义向量。
 *
 * <p>接口地址、模型和密钥均来自外部配置。密钥只用于请求头，不会写入数据库或日志。</p>
 */
@Service
@ConditionalOnProperty(
        prefix = "opspilot.knowledge.embedding",
        name = "mode",
        havingValue = "openai-compatible")
public class OpenAiCompatibleDocumentEmbeddingService implements DocumentEmbeddingService {

    private final RestClient restClient;
    private final KnowledgeProperties.Embedding properties;

    /**
     * 创建 OpenAI 兼容向量客户端。
     *
     * @param knowledgeProperties 知识库配置
     * @throws IllegalArgumentException 生产向量模式没有配置访问密钥时抛出
     */
    public OpenAiCompatibleDocumentEmbeddingService(KnowledgeProperties knowledgeProperties) {
        this.properties = knowledgeProperties.embedding();
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new IllegalArgumentException("openai-compatible 向量模式必须配置 API Key");
        }
        String baseUrl = properties.baseUrl().endsWith("/")
                ? properties.baseUrl()
                : properties.baseUrl() + "/";
        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
    }

    /**
     * 按配置批次调用远程向量接口，并保持输入输出顺序一致。
     *
     * @param texts 待向量化文本列表
     * @return 与输入顺序一致的向量列表
     * @throws IllegalStateException 远程响应为空、数量不符或维度不符时抛出
     */
    @Override
    public List<float[]> embed(List<String> texts) {
        List<float[]> result = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += properties.batchSize()) {
            int end = Math.min(start + properties.batchSize(), texts.size());
            result.addAll(requestBatch(texts.subList(start, end)));
        }
        return List.copyOf(result);
    }

    /**
     * 返回数据库约定的向量维度。
     *
     * @return 固定向量维度
     */
    @Override
    public int dimensions() {
        return properties.dimensions();
    }

    /**
     * 调用一次远程向量接口并校验响应结构。
     *
     * @param texts 当前批次文本
     * @return 按请求索引排序后的向量列表
     */
    private List<float[]> requestBatch(List<String> texts) {
        EmbeddingResponse response = restClient.post()
                .uri("embeddings")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey())
                .body(new EmbeddingRequest(properties.model(), texts, properties.dimensions()))
                .retrieve()
                .body(EmbeddingResponse.class);
        if (response == null || response.data() == null || response.data().size() != texts.size()) {
            throw new IllegalStateException("向量服务返回的数据数量与请求不一致");
        }
        List<EmbeddingData> ordered = response.data().stream()
                .sorted(Comparator.comparingInt(EmbeddingData::index))
                .toList();
        List<float[]> vectors = new ArrayList<>(ordered.size());
        for (EmbeddingData item : ordered) {
            if (item.embedding() == null || item.embedding().size() != properties.dimensions()) {
                throw new IllegalStateException("向量服务返回的维度与数据库配置不一致");
            }
            float[] vector = new float[properties.dimensions()];
            for (int index = 0; index < vector.length; index++) {
                vector[index] = item.embedding().get(index).floatValue();
            }
            vectors.add(vector);
        }
        return vectors;
    }

    /**
     * OpenAI 兼容向量请求结构。
     *
     * @param model 模型名称
     * @param input 当前批次文本
     * @param dimensions 期望向量维度
     */
    private record EmbeddingRequest(String model, List<String> input, int dimensions) {
    }

    /**
     * OpenAI 兼容向量响应结构。
     *
     * @param data 向量结果列表
     */
    private record EmbeddingResponse(List<EmbeddingData> data) {
    }

    /**
     * OpenAI 兼容单条向量结果。
     *
     * @param index 输入文本在批次中的位置
     * @param embedding 浮点向量
     */
    private record EmbeddingData(int index, List<Double> embedding) {
    }
}
