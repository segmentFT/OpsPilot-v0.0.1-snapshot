package com.example.opspilot.knowledge.service;

import com.example.opspilot.knowledge.domain.DocumentChunk;
import com.example.opspilot.knowledge.domain.DocumentFormat;
import com.example.opspilot.knowledge.domain.DocumentStatus;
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
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 知识文档后台导入处理器单元测试。
 */
class KnowledgeImportProcessorTests {

    private KnowledgeDocumentRepository repository;
    private DocumentStorage storage;
    private DocumentFormatDetector formatDetector;
    private DocumentTextExtractionService extractionService;
    private DocumentTextCleaner textCleaner;
    private DocumentTextChunker textChunker;
    private DocumentEmbeddingService embeddingService;
    private KnowledgeImportProcessor processor;

    /**
     * 为每个测试创建隔离的协作者替身和真实 JSON 序列化器。
     */
    @BeforeEach
    void setUp() {
        repository = mock(KnowledgeDocumentRepository.class);
        storage = mock(DocumentStorage.class);
        formatDetector = mock(DocumentFormatDetector.class);
        extractionService = mock(DocumentTextExtractionService.class);
        textCleaner = mock(DocumentTextCleaner.class);
        textChunker = mock(DocumentTextChunker.class);
        embeddingService = mock(DocumentEmbeddingService.class);
        processor = new KnowledgeImportProcessor(
                repository,
                storage,
                formatDetector,
                extractionService,
                textCleaner,
                textChunker,
                embeddingService,
                new ObjectMapper(),
                new KnowledgeIndexMetadata("test-model", "test-v1", "knowledge-v2"));
    }

    /**
     * 验证领取成功后会完整执行解析、分块、向量化和就绪提交。
     *
     * @throws Exception 测试存储或解析替身配置失败时抛出
     */
    @Test
    void shouldProcessClaimedDocumentAndPersistChunks() throws Exception {
        KnowledgeDocument document = document();
        byte[] content = "# 故障手册\n连接池耗尽时检查活跃连接数。".getBytes();
        float[] vector = new float[1536];
        vector[0] = 1.0F;
        when(repository.claimForProcessing(document.id())).thenReturn(true);
        when(repository.findById(document.id())).thenReturn(Optional.of(document));
        when(storage.open(document.storageKey())).thenReturn(new ByteArrayInputStream(content));
        when(formatDetector.detect(document.name(), content)).thenReturn(DocumentFormat.MARKDOWN);
        when(extractionService.extract(DocumentFormat.MARKDOWN, content)).thenReturn(new String(content));
        when(textCleaner.clean(any())).thenReturn("故障手册\n连接池耗尽时检查活跃连接数。");
        when(textChunker.chunk(any())).thenReturn(List.of("故障手册", "连接池耗尽时检查活跃连接数。"));
        when(embeddingService.embed(any())).thenReturn(List.of(vector, vector));
        when(embeddingService.dimensions()).thenReturn(1536);

        processor.process(new KnowledgeImportCommand(document.id()));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<DocumentChunk>> chunksCaptor = ArgumentCaptor.forClass(List.class);
        verify(repository).replaceChunksAndMarkReady(
                eq(document.id()),
                chunksCaptor.capture(),
                eq(new KnowledgeIndexMetadata("test-model", "test-v1", "knowledge-v2")));
        assertThat(chunksCaptor.getValue()).hasSize(2);
        assertThat(chunksCaptor.getValue().getFirst().metadataJson())
                .contains(document.id().toString(), document.projectId().toString());
        verify(repository, never()).markFailed(eq(document.id()), any());
    }

    /**
     * 验证重复消息未领取任务时不会读取文件或重复建立索引。
     */
    @Test
    void shouldIgnoreDuplicateCommandWhenClaimFails() {
        UUID documentId = UUID.randomUUID();
        when(repository.claimForProcessing(documentId)).thenReturn(false);

        processor.process(new KnowledgeImportCommand(documentId));

        verify(repository, never()).findById(documentId);
        verify(repository, never()).replaceChunksAndMarkReady(eq(documentId), any(), any());
    }

    /**
     * 创建测试知识文档元数据。
     *
     * @return 待处理文档
     */
    private KnowledgeDocument document() {
        Instant now = Instant.now();
        return new KnowledgeDocument(
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                "runbook.md",
                "text/markdown",
                DocumentStatus.PENDING,
                "project/document/runbook.md",
                null,
                100,
                "0".repeat(64),
                UUID.randomUUID(),
                0,
                now,
                now,
                null);
    }
}
