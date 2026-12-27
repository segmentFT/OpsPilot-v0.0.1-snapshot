package com.example.opspilot.knowledge.parser;

import com.example.opspilot.knowledge.config.KnowledgeProperties;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 文档文本清洗和重叠分块单元测试。
 */
class DocumentTextProcessingTests {

    /**
     * 验证清洗器能够统一空白，同时保留段落边界。
     */
    @Test
    void shouldCleanWhitespaceAndPreserveParagraphs() {
        DocumentTextCleaner cleaner = new DocumentTextCleaner();

        String cleaned = cleaner.clean("第一行  内容\r\n\r\n\r\n第二行\t内容\u200B");

        assertThat(cleaned).isEqualTo("第一行 内容\n\n第二行 内容");
    }

    /**
     * 验证长文本优先在自然边界切分，并保留配置的上下文重叠。
     */
    @Test
    void shouldChunkLongTextWithOverlap() {
        DocumentTextChunker chunker = new DocumentTextChunker(properties(100, 20));
        String text = "第一段。".repeat(20) + "\n\n" + "第二段。".repeat(20);

        List<String> chunks = chunker.chunk(text);

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allMatch(chunk -> !chunk.isBlank() && chunk.length() <= 100);
        assertThat(chunks.get(0).substring(chunks.get(0).length() - 10))
                .isSubstringOf(chunks.get(1));
    }

    /**
     * 创建测试专用知识库配置。
     *
     * @param maxCharacters 单块最大字符数
     * @param overlapCharacters 重叠字符数
     * @return 完整知识库配置
     */
    private KnowledgeProperties properties(int maxCharacters, int overlapCharacters) {
        return new KnowledgeProperties(
                Path.of("target/test-knowledge"),
                1024 * 1024,
                maxCharacters,
                overlapCharacters,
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
