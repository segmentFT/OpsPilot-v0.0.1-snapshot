package com.example.opspilot.knowledge.embedding;

import com.example.opspilot.knowledge.config.KnowledgeProperties;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 本地哈希向量实现单元测试。
 */
class HashingDocumentEmbeddingServiceTests {

    /**
     * 验证相同文本产生稳定且已经归一化的 1536 维向量。
     */
    @Test
    void shouldCreateDeterministicNormalizedVectors() {
        HashingDocumentEmbeddingService service = new HashingDocumentEmbeddingService(properties());

        List<float[]> first = service.embed(List.of("支付服务连接池耗尽"));
        List<float[]> second = service.embed(List.of("支付服务连接池耗尽"));

        assertThat(first).hasSize(1);
        assertThat(first.getFirst()).hasSize(1536).containsExactly(second.getFirst());
        double squareSum = 0;
        for (float value : first.getFirst()) {
            squareSum += value * value;
        }
        assertThat(squareSum).isCloseTo(1.0, org.assertj.core.data.Offset.offset(0.0001));
    }

    /**
     * 创建测试专用向量配置。
     *
     * @return 完整知识库配置
     */
    private KnowledgeProperties properties() {
        return new KnowledgeProperties(
                Path.of("target/test-knowledge"),
                1024 * 1024,
                1000,
                100,
                "local",
                1,
                "test-topic",
                "test-group",
                Duration.ofSeconds(1),
                new KnowledgeProperties.Embedding(
                        "hashing",
                        1536,
                        8,
                        "https://example.invalid/v1",
                        "",
                        "test-model",
                        "v1",
                        "knowledge-v2"));
    }
}
