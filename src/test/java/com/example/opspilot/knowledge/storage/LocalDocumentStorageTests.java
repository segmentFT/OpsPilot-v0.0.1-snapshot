package com.example.opspilot.knowledge.storage;

import com.example.opspilot.knowledge.config.KnowledgeProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 本地知识文件存储的完整性和路径边界单元测试。
 */
class LocalDocumentStorageTests {

    /** JUnit 为每个测试类提供的隔离临时目录。 */
    @TempDir
    private Path temporaryDirectory;

    /**
     * 验证保存结果包含正确大小、稳定 SHA-256 摘要，并能按存储键读回原始内容。
     *
     * @throws Exception 文件保存或读取失败时抛出
     */
    @Test
    void shouldStoreContentWithChecksum() throws Exception {
        LocalDocumentStorage storage = new LocalDocumentStorage(properties());
        byte[] content = "知识库文件完整性".getBytes(StandardCharsets.UTF_8);

        StoredDocument stored = storage.save(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "runbook.md",
                new ByteArrayInputStream(content));

        assertThat(stored.size()).isEqualTo(content.length);
        assertThat(stored.checksumSha256()).hasSize(64);
        try (var inputStream = storage.open(stored.storageKey())) {
            assertThat(inputStream.readAllBytes()).containsExactly(content);
        }
    }

    /**
     * 验证恶意相对路径不能越过知识库配置根目录。
     */
    @Test
    void shouldRejectPathTraversalStorageKey() {
        LocalDocumentStorage storage = new LocalDocumentStorage(properties());

        assertThatThrownBy(() -> storage.open("../outside.txt"))
                .isInstanceOf(IOException.class);
    }

    /**
     * 创建使用临时目录的测试配置。
     *
     * @return 完整知识库配置
     */
    private KnowledgeProperties properties() {
        return new KnowledgeProperties(
                temporaryDirectory.resolve("knowledge"),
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
