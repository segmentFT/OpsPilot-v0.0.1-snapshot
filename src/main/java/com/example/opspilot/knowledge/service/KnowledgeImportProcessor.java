package com.example.opspilot.knowledge.service;

import com.example.opspilot.knowledge.domain.DocumentChunk;
import com.example.opspilot.knowledge.domain.DocumentFormat;
import com.example.opspilot.knowledge.domain.KnowledgeDocument;
import com.example.opspilot.knowledge.domain.KnowledgeImportCommand;
import com.example.opspilot.knowledge.domain.KnowledgeIndexMetadata;
import com.example.opspilot.knowledge.embedding.DocumentEmbeddingService;
import com.example.opspilot.knowledge.parser.DocumentFormatDetector;
import com.example.opspilot.knowledge.parser.DocumentTextChunker;
import com.example.opspilot.knowledge.parser.DocumentTextCleaner;
import com.example.opspilot.knowledge.parser.DocumentTextExtractionService;
import com.example.opspilot.knowledge.repository.KnowledgeDocumentRepository;
import com.example.opspilot.knowledge.storage.DocumentStorage;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 执行知识文档解析、清洗、分块、向量生成和索引入库的后台处理器。
 *
 * <p>处理器首先通过数据库条件更新领取任务，因此进程内重复提交或 Kafka 重复投递不会产生重复文本块。</p>
 */
@Service
public class KnowledgeImportProcessor {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeImportProcessor.class);

    private final KnowledgeDocumentRepository repository;
    private final DocumentStorage storage;
    private final DocumentFormatDetector formatDetector;
    private final DocumentTextExtractionService extractionService;
    private final DocumentTextCleaner textCleaner;
    private final DocumentTextChunker textChunker;
    private final DocumentEmbeddingService embeddingService;
    private final ObjectMapper objectMapper;
    private final KnowledgeIndexMetadata indexMetadata;

    /**
     * 创建知识文档后台处理器。
     *
     * @param repository 知识文档仓储
     * @param storage 原始文件存储
     * @param formatDetector 文件格式识别器
     * @param extractionService 文本提取服务
     * @param textCleaner 文本清洗器
     * @param textChunker 文本分块器
     * @param embeddingService 向量生成服务
     * @param objectMapper JSON 序列化器
     * @param indexMetadata 当前向量模型和索引规则版本
     */
    @Autowired
    public KnowledgeImportProcessor(
            KnowledgeDocumentRepository repository,
            DocumentStorage storage,
            DocumentFormatDetector formatDetector,
            DocumentTextExtractionService extractionService,
            DocumentTextCleaner textCleaner,
            DocumentTextChunker textChunker,
            DocumentEmbeddingService embeddingService,
            ObjectMapper objectMapper,
            KnowledgeIndexMetadata indexMetadata) {
        this.repository = repository;
        this.storage = storage;
        this.formatDetector = formatDetector;
        this.extractionService = extractionService;
        this.textCleaner = textCleaner;
        this.textChunker = textChunker;
        this.embeddingService = embeddingService;
        this.objectMapper = objectMapper;
        this.indexMetadata = indexMetadata;
    }

    /**
     * 幂等处理一个导入命令。
     *
     * <p>未能领取任务时直接返回。领取成功后的任何异常都会记录完整服务端日志，并把文档更新为带安全摘要的失败状态。</p>
     *
     * @param command 待处理导入命令
     */
    public void process(KnowledgeImportCommand command) {
        if (command == null || command.documentId() == null) {
            throw new IllegalArgumentException("知识库导入命令和文档标识不能为空");
        }
        UUID documentId = command.documentId();
        if (!repository.claimForProcessing(documentId)) {
            return;
        }
        try {
            KnowledgeDocument document = repository.findById(documentId)
                    .orElseThrow(() -> new IllegalStateException("已领取的知识文档不存在"));
            byte[] content = readStoredContent(document.storageKey());
            DocumentFormat format = formatDetector.detect(document.name(), content);
            String cleanedText = textCleaner.clean(extractionService.extract(format, content));
            if (cleanedText.isBlank()) {
                throw new EmptyDocumentTextException();
            }
            List<String> texts = textChunker.chunk(cleanedText);
            if (texts.isEmpty()) {
                throw new EmptyDocumentTextException();
            }
            List<float[]> embeddings = embeddingService.embed(texts);
            validateEmbeddings(texts, embeddings);
            repository.replaceChunksAndMarkReady(
                    documentId,
                    buildChunks(document, texts, embeddings),
                    indexMetadata);
        } catch (Exception exception) {
            log.error("知识文档导入失败，documentId={}", documentId, exception);
            repository.markFailed(documentId, safeFailureReason(exception));
        }
    }

    /**
     * 从存储系统完整读取已经通过上传大小限制的原始文件。
     *
     * @param storageKey 文件相对存储键
     * @return 文件字节数组
     * @throws IOException 文件读取失败时抛出
     */
    private byte[] readStoredContent(String storageKey) throws IOException {
        try (InputStream inputStream = storage.open(storageKey)) {
            return inputStream.readAllBytes();
        }
    }

    /**
     * 验证向量服务的数量和维度契约。
     *
     * @param texts 输入文本列表
     * @param embeddings 向量服务返回结果
     * @throws IllegalStateException 数量或任一向量维度不符合约定时抛出
     */
    private void validateEmbeddings(List<String> texts, List<float[]> embeddings) {
        if (embeddings == null || embeddings.size() != texts.size()) {
            throw new IllegalStateException("向量数量与文本块数量不一致");
        }
        for (float[] embedding : embeddings) {
            if (embedding == null || embedding.length != embeddingService.dimensions()) {
                throw new IllegalStateException("向量维度与数据库约定不一致");
            }
        }
    }

    /**
     * 组装带引用元数据的文本块对象。
     *
     * @param document 文档元数据
     * @param texts 分块文本
     * @param embeddings 对应向量
     * @return 等待事务写入的文本块列表
     * @throws JsonProcessingException 元数据 JSON 序列化失败时抛出
     */
    private List<DocumentChunk> buildChunks(
            KnowledgeDocument document,
            List<String> texts,
            List<float[]> embeddings) throws JsonProcessingException {
        List<DocumentChunk> chunks = new ArrayList<>(texts.size());
        for (int index = 0; index < texts.size(); index++) {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("projectId", document.projectId().toString());
            if (document.serviceId() != null) {
                metadata.put("serviceId", document.serviceId().toString());
            }
            metadata.put("documentId", document.id().toString());
            metadata.put("documentName", document.name());
            metadata.put("contentType", document.contentType());
            metadata.put("chunkIndex", index);
            chunks.add(new DocumentChunk(
                    UUID.randomUUID(),
                    document.id(),
                    index,
                    texts.get(index),
                    embeddings.get(index),
                    objectMapper.writeValueAsString(metadata)));
        }
        return List.copyOf(chunks);
    }

    /**
     * 将内部异常归类为允许项目成员查看的中文失败摘要。
     *
     * @param exception 导入过程异常
     * @return 不含堆栈、存储路径、密钥和下游原始响应的摘要
     */
    private String safeFailureReason(Exception exception) {
        if (exception instanceof EmptyDocumentTextException) {
            return "文档中没有可用于建立索引的文本；扫描版 PDF 需要先完成 OCR";
        }
        if (exception instanceof IOException) {
            return "原始文件无法读取或解析，请检查文件是否损坏、加密或编码不正确";
        }
        return "文本向量生成或索引写入失败，请检查向量服务与数据库状态后重试";
    }

    /**
     * 表示文档解析成功但没有获得可索引文本的内部异常。
     */
    private static final class EmptyDocumentTextException extends RuntimeException {

        /**
         * 创建无可索引文本异常。
         */
        private EmptyDocumentTextException() {
            super("文档没有可索引文本");
        }
    }
}
