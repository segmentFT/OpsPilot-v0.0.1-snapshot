package com.example.opspilot.knowledge.service;

import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.knowledge.config.KnowledgeProperties;
import com.example.opspilot.knowledge.config.KnowledgeSearchProperties;
import com.example.opspilot.knowledge.embedding.DocumentEmbeddingService;
import com.example.opspilot.knowledge.domain.KnowledgeIndexMetadata;
import com.example.opspilot.knowledge.search.KnowledgeSearchCandidate;
import com.example.opspilot.knowledge.search.KnowledgeSearchRepository;
import com.example.opspilot.knowledge.search.KnowledgeSearchReranker;
import com.example.opspilot.knowledge.web.KnowledgeSearchRequest;
import com.example.opspilot.knowledge.web.KnowledgeSearchResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 知识库检索应用服务单元测试。
 */
class KnowledgeSearchServiceTests {

    private DocumentEmbeddingService embeddingService;
    private KnowledgeSearchRepository searchRepository;
    private KnowledgeSearchReranker reranker;
    private KnowledgeSearchService searchService;

    /**
     * 为每个测试创建隔离的向量服务、仓储和重排器替身。
     */
    @BeforeEach
    void setUp() {
        embeddingService = mock(DocumentEmbeddingService.class);
        searchRepository = mock(KnowledgeSearchRepository.class);
        reranker = mock(KnowledgeSearchReranker.class);
        searchService = new KnowledgeSearchService(
                embeddingService,
                searchRepository,
                reranker,
                new KnowledgeSearchProperties(5, 20, 0.70D, 3,
                        "vector", 12, 60, 1D, 1D),
                properties());
    }

    /**
     * 验证服务会生成问题向量、按配置放大候选集，并返回重排结果。
     */
    @Test
    void shouldEmbedQueryAndReturnRerankedHits() {
        UUID projectId = UUID.randomUUID();
        float[] queryVector = new float[1536];
        queryVector[0] = 1F;
        KnowledgeSearchCandidate candidate = candidate(projectId);
        when(embeddingService.embed(List.of("连接池耗尽如何处理"))).thenReturn(List.of(queryVector));
        // 哈希向量实现会写入稳定的算法标识，测试应与生产配置解析结果保持一致。
        KnowledgeIndexMetadata metadata = new KnowledgeIndexMetadata(
                "hashing-character-ngram", "v1", "knowledge-v2");
        when(searchRepository.searchVector(
                eq(projectId), eq(null), eq(queryVector), eq(15), eq(0.70D), eq(metadata)))
                .thenReturn(List.of(candidate));
        when(reranker.rerank(List.of(candidate), 5)).thenReturn(List.of(candidate));

        KnowledgeSearchResponse response = searchService.search(
                projectId,
                new KnowledgeSearchRequest("连接池耗尽如何处理", null, null, null));

        assertThat(response.query()).isEqualTo("连接池耗尽如何处理");
        assertThat(response.hits()).hasSize(1);
        verify(embeddingService).embed(List.of("连接池耗尽如何处理"));
        verify(searchRepository).searchVector(
                eq(projectId), eq(null), eq(queryVector), eq(15), eq(0.70D), eq(metadata));
        verify(searchRepository, never()).searchKeyword(any(), any(), any(), anyInt(), any());
    }

    /**
     * 验证超过配置上限的结果数会被拒绝，且不会调用外部向量服务。
     */
    @Test
    void shouldRejectTopKBeyondConfiguredLimit() {
        assertThatThrownBy(() -> searchService.search(
                        UUID.randomUUID(),
                        new KnowledgeSearchRequest("查询问题", null, 21, null)))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));

        verify(embeddingService, never()).embed(any());
    }

    /**
     * 验证混合模式在向量服务短暂不可用时仍可使用当前索引版本的关键词证据完成降级检索。
     */
    @Test
    void shouldFallbackToKeywordChannelWhenEmbeddingServiceIsUnavailable() {
        UUID projectId = UUID.randomUUID();
        KnowledgeSearchCandidate candidate = candidate(projectId);
        KnowledgeIndexMetadata metadata = new KnowledgeIndexMetadata(
                "hashing-character-ngram", "v1", "knowledge-v2");
        KnowledgeSearchService hybridService = new KnowledgeSearchService(
                embeddingService,
                searchRepository,
                reranker,
                new KnowledgeSearchProperties(5, 20, 0.70D, 3,
                        "hybrid", 12, 60, 1D, 1D),
                properties());
        when(embeddingService.embed(List.of("HikariPool-1 连接池耗尽")))
                .thenThrow(new IllegalStateException("向量服务暂时不可用"));
        when(searchRepository.searchKeyword(
                eq(projectId), eq(null), anyList(), eq(15), eq(metadata)))
                .thenReturn(List.of(candidate));
        when(reranker.rerank(List.of(candidate), 5)).thenReturn(List.of(candidate));

        KnowledgeSearchResponse response = hybridService.search(
                projectId,
                new KnowledgeSearchRequest("HikariPool-1 连接池耗尽", null, null, null));

        assertThat(response.retrievalMode()).isEqualTo("hybrid_keyword_fallback");
        assertThat(response.vectorCandidateCount()).isZero();
        assertThat(response.keywordCandidateCount()).isEqualTo(1);
        assertThat(response.keywordTerms()).contains("hikaripool-1");
        verify(searchRepository, never()).searchVector(
                any(), any(), any(), anyInt(), anyDouble(), any());
    }

    /**
     * 创建测试用知识库向量配置。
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

    /**
     * 创建测试用检索候选。
     *
     * @param projectId 项目唯一标识
     * @return 检索候选
     */
    private KnowledgeSearchCandidate candidate(UUID projectId) {
        float[] vector = new float[1536];
        vector[0] = 1F;
        return new KnowledgeSearchCandidate(
                UUID.randomUUID(),
                UUID.randomUUID(),
                projectId,
                null,
                "runbook.md",
                "text/markdown",
                0,
                "连接池耗尽时检查活跃连接数。",
                0.92D,
                vector);
    }
}
