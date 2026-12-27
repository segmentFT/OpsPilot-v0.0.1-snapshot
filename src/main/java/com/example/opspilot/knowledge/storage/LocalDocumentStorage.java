package com.example.opspilot.knowledge.storage;

import com.example.opspilot.knowledge.config.KnowledgeProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.DigestInputStream;
import java.util.HexFormat;
import java.util.UUID;

/**
 * 基于本地文件系统的原始知识文件存储实现。
 *
 * <p>文件按项目和文档 UUID 隔离保存。所有读取和删除路径都会经过根目录边界检查，防止路径穿越访问工作区外文件。</p>
 */
@Component
public class LocalDocumentStorage implements DocumentStorage {

    private final Path storageRoot;

    /**
     * 创建本地文件存储并解析规范根目录。
     *
     * @param properties 知识库配置
     */
    public LocalDocumentStorage(KnowledgeProperties properties) {
        this.storageRoot = properties.storageRoot().toAbsolutePath().normalize();
    }

    /**
     * 将上传流写入临时文件，在完成 SHA-256 计算后原子移动到目标位置。
     *
     * @param projectId 所属项目唯一标识
     * @param documentId 文档唯一标识
     * @param originalFilename 原始文件名
     * @param content 文件内容流
     * @return 存储结果
     * @throws IOException 文件系统操作失败时抛出
     */
    @Override
    public StoredDocument save(
            UUID projectId,
            UUID documentId,
            String originalFilename,
            InputStream content) throws IOException {
        String safeFilename = sanitizeFilename(originalFilename);
        String storageKey = projectId + "/" + documentId + "/" + safeFilename;
        Path target = resolveSafePath(storageKey);
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), "upload-", ".tmp");
        try {
            MessageDigest digest = sha256Digest();
            long size;
            try (DigestInputStream digestInput = new DigestInputStream(content, digest)) {
                size = Files.copy(digestInput, temporary, StandardCopyOption.REPLACE_EXISTING);
            }
            moveIntoPlace(temporary, target);
            return new StoredDocument(storageKey, size, HexFormat.of().formatHex(digest.digest()));
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * 打开根目录内的已保存文件。
     *
     * @param storageKey 相对存储键
     * @return 文件输入流
     * @throws IOException 文件不存在或不能读取时抛出
     */
    @Override
    public InputStream open(String storageKey) throws IOException {
        return Files.newInputStream(resolveSafePath(storageKey));
    }

    /**
     * 删除根目录内的文件，并尝试清理文档级空目录。
     *
     * @param storageKey 相对存储键
     * @throws IOException 删除失败时抛出
     */
    @Override
    public void delete(String storageKey) throws IOException {
        Path target = resolveSafePath(storageKey);
        Files.deleteIfExists(target);
        Path parent = target.getParent();
        if (parent != null && !parent.equals(storageRoot)) {
            try {
                Files.deleteIfExists(parent);
            } catch (IOException ignored) {
                // 目录仍包含其他文件时无需清理，原始删除结果已经成功。
            }
        }
    }

    /**
     * 将客户端文件名压缩为不含目录语义的安全名称。
     *
     * @param originalFilename 客户端提交的原始文件名
     * @return 可作为单个路径段使用的文件名
     */
    private String sanitizeFilename(String originalFilename) {
        String filename = originalFilename == null ? "document" : originalFilename;
        filename = filename.replace('\\', '/');
        filename = filename.substring(filename.lastIndexOf('/') + 1);
        filename = filename.replaceAll("[^A-Za-z0-9._-]", "_");
        return filename.isBlank() ? "document" : filename;
    }

    /**
     * 将相对存储键解析为根目录内的规范路径。
     *
     * @param storageKey 待解析的相对键
     * @return 已确认位于存储根目录内的绝对路径
     * @throws IOException 键为空、使用绝对路径或越过根目录时抛出
     */
    private Path resolveSafePath(String storageKey) throws IOException {
        if (storageKey == null || storageKey.isBlank()) {
            throw new IOException("文件存储键不能为空");
        }
        Path relative = Path.of(storageKey);
        if (relative.isAbsolute()) {
            throw new IOException("文件存储键不能使用绝对路径");
        }
        Path resolved = storageRoot.resolve(relative).normalize();
        if (!resolved.startsWith(storageRoot)) {
            throw new IOException("文件存储键超出知识库根目录");
        }
        return resolved;
    }

    /**
     * 优先使用原子移动提交完整文件，在文件系统不支持时退化为同目录普通替换。
     *
     * @param temporary 已完整写入的临时文件
     * @param target 最终目标文件
     * @throws IOException 两种移动方式均失败时抛出
     */
    private void moveIntoPlace(Path temporary, Path target) throws IOException {
        try {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * 创建 SHA-256 摘要计算器。
     *
     * @return SHA-256 消息摘要实例
     * @throws IllegalStateException 当前 Java 运行时异常缺少标准 SHA-256 算法时抛出
     */
    private MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("当前 Java 运行时不支持 SHA-256", exception);
        }
    }
}
