package com.example.opspilot.knowledge.service;

import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.common.observability.OpsPilotTelemetry;
import com.example.opspilot.knowledge.config.KnowledgeProperties;
import com.example.opspilot.knowledge.config.KnowledgeSearchProperties;
import com.example.opspilot.knowledge.embedding.DocumentEmbeddingService;
import com.example.opspilot.knowledge.domain.KnowledgeIndexMetadata;
import com.example.opspilot.knowledge.search.HybridKnowledgeSearchFusion;
import com.example.opspilot.knowledge.search.KnowledgeKeywordExtractor;
import com.example.opspilot.knowledge.search.KnowledgeSearchCandidate;
import com.example.opspilot.knowledge.search.KnowledgeSearchRepository;
import com.example.opspilot.knowledge.search.KnowledgeSearchReranker;
import com.example.opspilot.knowledge.web.KnowledgeSearchRequest;
import com.example.opspilot.knowledge.web.KnowledgeSearchResponse;
import io.micrometer.observation.Observation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 知识库 RAG 检索应用服务。
 *
 * <p>该服务只负责检索和引用返回，不生成模型答案。后续 Agent 编排可以直接使用本服务返回的
 * 文本片段作为上下文，从而把检索、回答和工具调用保持在清晰的模块边界内。</p>
 */
@Service
public class KnowledgeSearchService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeSearchService.class);

    private final DocumentEmbeddingService embeddingService;
    private final KnowledgeSearchRepository searchRepository;
    private final KnowledgeSearchReranker reranker;
    private final KnowledgeSearchProperties searchProperties;
    private final int embeddingDimensions;
    private final OpsPilotTelemetry telemetry;
    private final KnowledgeKeywordExtractor keywordExtractor;
    private final HybridKnowledgeSearchFusion searchFusion;
    private final KnowledgeIndexMetadata indexMetadata;

    /**
     * 创建知识库检索服务。
     *
     * @param embeddingService 问题向量生成服务，必须与导入阶段使用相同的向量模型和维度
     * @param searchRepository pgvector 检索仓储
     * @param reranker 候选结果重排器
     * @param searchProperties 检索默认参数和边界
     * @param knowledgeProperties 知识库向量配置
     * @param keywordExtractor 从问题中提取有限精确词项的组件
     * @param searchFusion 融合向量和关键词排名的组件
     * @param indexMetadata 当前允许参与检索的模型与索引版本
     * @param telemetry RAG 指标和 OpenTelemetry 业务跨度组件
     */
    @Autowired
    public KnowledgeSearchService(
            DocumentEmbeddingService embeddingService,
            KnowledgeSearchRepository searchRepository,
            KnowledgeSearchReranker reranker,
            KnowledgeSearchProperties searchProperties,
            KnowledgeProperties knowledgeProperties,
            KnowledgeKeywordExtractor keywordExtractor,
            HybridKnowledgeSearchFusion searchFusion,
            KnowledgeIndexMetadata indexMetadata,
            OpsPilotTelemetry telemetry) {
        this.embeddingService = embeddingService;
        this.searchRepository = searchRepository;
        this.reranker = reranker;
        this.searchProperties = searchProperties;
        this.embeddingDimensions = knowledgeProperties.embedding().dimensions();
        this.telemetry = telemetry;
        this.keywordExtractor = keywordExtractor;
        this.searchFusion = searchFusion;
        this.indexMetadata = indexMetadata;
    }

    /**
     * 创建不依赖 Spring 可观测性基础设施的检索服务。
     *
     * <p>该重载保留给已有单元测试和嵌入式调用方，生产环境由 Spring 使用包含
     * {@link OpsPilotTelemetry} 的构造方法。</p>
     *
     * @param embeddingService 问题向量生成服务
     * @param searchRepository 向量检索仓储
     * @param reranker 候选结果重排器
     * @param searchProperties 检索配置
     * @param knowledgeProperties 知识库配置
     */
    public KnowledgeSearchService(
            DocumentEmbeddingService embeddingService,
            KnowledgeSearchRepository searchRepository,
            KnowledgeSearchReranker reranker,
            KnowledgeSearchProperties searchProperties,
            KnowledgeProperties knowledgeProperties) {
        this(
                embeddingService,
                searchRepository,
                reranker,
                searchProperties,
                knowledgeProperties,
                new KnowledgeKeywordExtractor(),
                new HybridKnowledgeSearchFusion(),
                new KnowledgeIndexMetadata(
                        knowledgeProperties.embedding().effectiveModel(),
                        knowledgeProperties.embedding().version(),
                        knowledgeProperties.embedding().indexVersion()),
                OpsPilotTelemetry.noOp());
    }

    /**
     * 在项目范围内执行向量召回、关键词召回、RRF 融合和多样性重排。
     *
     * @param projectId 项目唯一标识
     * @param request 检索请求
     * @return 包含命中文本和引用位置的检索响应
     * @throws BusinessException 请求为空、参数越界或检索依赖不可用时抛出
     */
    public KnowledgeSearchResponse search(UUID projectId, KnowledgeSearchRequest request) {
        long startedNanos = System.nanoTime();
        UUID serviceId = request == null ? null : request.serviceId();
        Observation observation = telemetry.startObservation(
                "opspilot.rag.search",
                "rag search",
                Map.of(),
                Map.of(
                        "project.id", projectId == null ? "" : projectId.toString(),
                        "service.id", serviceId == null ? "" : serviceId.toString()));
        String outcome = ErrorCode.INTERNAL_ERROR.code();
        Throwable failure = null;
        int hitCount = 0;
        try (Observation.Scope ignored = observation.openScope()) {
            if (projectId == null || request == null || request.query() == null || request.query().isBlank()) {
                throw new BusinessException(ErrorCode.INVALID_REQUEST, "检索问题不能为空");
            }
            int topK = resolveTopK(request.topK());
            double threshold = resolveThreshold(request.similarityThreshold());
            int candidateLimit = Math.min(
                    topK * searchProperties.candidateMultiplier(),
                    searchProperties.maxTopK() * searchProperties.candidateMultiplier());
            List<String> keywordTerms = searchProperties.hybridEnabled()
                    ? keywordExtractor.extract(request.query(), searchProperties.maxKeywordTerms())
                    : List.of();
            float[] queryEmbedding = null;
            boolean keywordFallback = false;
            try {
                queryEmbedding = embedQuery(request.query());
            } catch (BusinessException exception) {
                if (!searchProperties.hybridEnabled() || keywordTerms.isEmpty()) {
                    throw exception;
                }
                keywordFallback = true;
                log.warn("知识库向量服务不可用，检索降级为当前版本的关键词通道，projectId={}", projectId);
            }
            List<KnowledgeSearchCandidate> vectorCandidates = queryEmbedding == null
                    ? List.of()
                    : searchRepository.searchVector(
                            projectId,
                            request.serviceId(),
                            queryEmbedding,
                            candidateLimit,
                            threshold,
                            indexMetadata);
            List<KnowledgeSearchCandidate> keywordCandidates = keywordTerms.isEmpty()
                    ? List.of()
                    : searchRepository.searchKeyword(
                            projectId,
                            request.serviceId(),
                            keywordTerms,
                            candidateLimit,
                            indexMetadata);
            List<KnowledgeSearchCandidate> candidates = searchProperties.hybridEnabled()
                    ? searchFusion.fuse(
                            vectorCandidates,
                            keywordCandidates,
                            candidateLimit,
                            searchProperties.reciprocalRankConstant(),
                            searchProperties.vectorWeight(),
                            searchProperties.keywordWeight())
                    : vectorCandidates;
            List<KnowledgeSearchCandidate> reranked = reranker.rerank(candidates, topK);
            KnowledgeSearchResponse response = KnowledgeSearchResponse.from(
                    request.query(),
                    topK,
                    threshold,
                    keywordFallback
                            ? "hybrid_keyword_fallback"
                            : searchProperties.mode().toLowerCase(Locale.ROOT),
                    keywordTerms,
                    vectorCandidates.size(),
                    keywordCandidates.size(),
                    reranked);
            hitCount = response.hits().size();
            outcome = keywordFallback ? "degraded_keyword_fallback" : "success";
            return response;
        } catch (DataAccessException | IllegalStateException exception) {
            failure = exception;
            outcome = ErrorCode.KNOWLEDGE_SEARCH_UNAVAILABLE.code();
            log.error("知识库混合检索失败，projectId={}", projectId, exception);
            throw new BusinessException(ErrorCode.KNOWLEDGE_SEARCH_UNAVAILABLE);
        } catch (RuntimeException exception) {
            failure = exception;
            outcome = exception instanceof BusinessException businessException
                    ? businessException.getErrorCode().code()
                    : ErrorCode.INTERNAL_ERROR.code();
            throw exception;
        } finally {
            telemetry.recordKnowledgeSearch(outcome, System.nanoTime() - startedNanos, hitCount);
            telemetry.finishObservation(observation, outcome, failure);
        }
    }

    /**
     * 生成单条问题向量并校验其数量和维度。
     *
     * @param query 用户问题
     * @return 与数据库向量字段兼容的问题向量
     * @throws BusinessException 向量服务不可用或返回维度错误时抛出
     */
    private float[] embedQuery(String query) {
        try {
            List<float[]> vectors = embeddingService.embed(List.of(query));
            if (vectors == null || vectors.size() != 1
                    || vectors.getFirst() == null
                    || vectors.getFirst().length != embeddingDimensions) {
                throw new IllegalStateException("问题向量数量或维度不正确");
            }
            return vectors.getFirst();
        } catch (RuntimeException exception) {
            // 外部向量服务异常由调用方决定是失败还是降级；这里只记录异常类型，避免重复打印堆栈。
            log.warn("知识库检索问题向量生成失败，异常类型={}", exception.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.KNOWLEDGE_SEARCH_UNAVAILABLE);
        }
    }

    /**
     * 解析并限制最终返回数量。
     *
     * @param requestedTopK 请求指定的结果数，可以为空
     * @return 生效的结果数
     * @throws BusinessException 结果数超过配置上限时抛出
     */
    private int resolveTopK(Integer requestedTopK) {
        int topK = requestedTopK == null ? searchProperties.defaultTopK() : requestedTopK;
        if (topK <= 0 || topK > searchProperties.maxTopK()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST,
                    "检索结果数必须位于 1 到 " + searchProperties.maxTopK() + " 之间");
        }
        return topK;
    }

    /**
     * 解析并校验相似度阈值。
     *
     * @param requestedThreshold 请求指定的阈值，可以为空
     * @return 生效的相似度阈值
     * @throws BusinessException 阈值不在 0 到 1 之间时抛出
     */
    private double resolveThreshold(Double requestedThreshold) {
        double threshold = requestedThreshold == null
                ? searchProperties.defaultSimilarityThreshold()
                : requestedThreshold;
        if (threshold < 0D || threshold > 1D) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "相似度阈值必须位于 0 到 1 之间");
        }
        return threshold;
    }
}
