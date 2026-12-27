package com.example.opspilot.knowledge.service;

import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.knowledge.config.KnowledgeProperties;
import com.example.opspilot.knowledge.domain.DocumentFormat;
import com.example.opspilot.knowledge.domain.DocumentStatus;
import com.example.opspilot.knowledge.domain.KnowledgeDocument;
import com.example.opspilot.knowledge.domain.KnowledgeImportCommand;
import com.example.opspilot.knowledge.parser.DocumentFormatDetector;
import com.example.opspilot.knowledge.repository.KnowledgeDocumentRepository;
import com.example.opspilot.knowledge.storage.DocumentStorage;
import com.example.opspilot.knowledge.storage.StoredDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 负责知识文档上传、状态查询和失败重试的应用服务。
 */
@Service
public class KnowledgeDocumentService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeDocumentService.class);
    private static final int LIST_LIMIT = 100;

    private final KnowledgeProperties properties;
    private final DocumentFormatDetector formatDetector;
    private final DocumentStorage storage;
    private final KnowledgeDocumentRepository repository;
    private final KnowledgeImportQueue importQueue;

    /**
     * 创建知识文档应用服务。
     *
     * @param properties 知识库配置
     * @param formatDetector 文件格式识别器
     * @param storage 原始文件存储
     * @param repository 知识文档仓储
     * @param importQueue 异步导入任务队列
     */
    public KnowledgeDocumentService(
            KnowledgeProperties properties,
            DocumentFormatDetector formatDetector,
            DocumentStorage storage,
            KnowledgeDocumentRepository repository,
            KnowledgeImportQueue importQueue) {
        this.properties = properties;
        this.formatDetector = formatDetector;
        this.storage = storage;
        this.repository = repository;
        this.importQueue = importQueue;
    }

    /**
     * 校验并保存上传文件，然后分发异步导入任务。
     *
     * @param projectId 所属项目唯一标识
     * @param serviceId 可选的关联服务唯一标识
     * @param createdBy 上传用户唯一标识
     * @param file Spring MVC 上传文件
     * @return 已进入异步导入流程的文档元数据
     * @throws BusinessException 文件无效、服务归属错误、存储失败或任务无法分发时抛出
     */
    public KnowledgeDocument upload(
            UUID projectId,
            UUID serviceId,
            UUID createdBy,
            MultipartFile file) {
        byte[] content = readAndValidateSize(file);
        String filename = normalizeFilename(file.getOriginalFilename());
        DocumentFormat format = formatDetector.detect(filename, content);
        validateServiceOwnership(projectId, serviceId);

        UUID documentId = UUID.randomUUID();
        StoredDocument storedDocument = saveFile(projectId, documentId, filename, content);
        Instant now = Instant.now();
        KnowledgeDocument document = new KnowledgeDocument(
                documentId,
                projectId,
                serviceId,
                filename,
                format.contentType(),
                DocumentStatus.PENDING,
                storedDocument.storageKey(),
                null,
                storedDocument.size(),
                storedDocument.checksumSha256(),
                createdBy,
                0,
                properties.embedding().effectiveModel(),
                properties.embedding().version(),
                properties.embedding().indexVersion(),
                now,
                now,
                null);
        try {
            repository.create(document);
        } catch (RuntimeException exception) {
            rollbackStoredFile(storedDocument.storageKey());
            throw exception;
        }
        dispatch(documentId);
        return repository.findById(documentId).orElse(document);
    }

    /**
     * 查询项目内指定知识文档的最新状态。
     *
     * @param projectId 项目唯一标识
     * @param documentId 文档唯一标识
     * @return 文档最新元数据
     * @throws BusinessException 文档不存在或不属于当前项目时抛出
     */
    public KnowledgeDocument get(UUID projectId, UUID documentId) {
        return repository.findByProjectIdAndId(projectId, documentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.KNOWLEDGE_DOCUMENT_NOT_FOUND));
    }

    /**
     * 查询项目最近上传的知识文档。
     *
     * @param projectId 项目唯一标识
     * @return 最多一百条文档元数据
     */
    public List<KnowledgeDocument> list(UUID projectId) {
        return repository.findRecentByProjectId(projectId, LIST_LIMIT);
    }

    /**
     * 将项目内失败文档重新加入异步导入队列。
     *
     * @param projectId 项目唯一标识
     * @param documentId 文档唯一标识
     * @return 重试分发后的最新文档元数据
     * @throws BusinessException 文档不存在、状态不是失败或任务无法分发时抛出
     */
    public KnowledgeDocument retry(UUID projectId, UUID documentId) {
        get(projectId, documentId);
        if (!repository.resetFailedForRetry(documentId)) {
            throw new BusinessException(ErrorCode.KNOWLEDGE_DOCUMENT_STATE_CONFLICT);
        }
        dispatch(documentId);
        return get(projectId, documentId);
    }

    /**
     * 使用当前 Embedding 模型和知识索引版本重新处理已有文档。
     *
     * <p>第二版阶段二引入模型与索引版本隔离，旧版本文档不会混入当前检索结果。该操作允许
     * 项目知识库管理员显式重建 READY 或 FAILED 文档；处理期间文档暂时不参与检索，新的
     * 文本块和版本信息会在导入处理器的数据库事务中一并提交。</p>
     *
     * @param projectId 项目唯一标识
     * @param documentId 项目内待重建的文档唯一标识
     * @return 已重新进入异步处理流程的文档状态
     * @throws BusinessException 文档不存在、状态正在处理中或队列不可用时抛出
     */
    public KnowledgeDocument reindex(UUID projectId, UUID documentId) {
        get(projectId, documentId);
        if (!repository.resetForReindex(documentId)) {
            throw new BusinessException(ErrorCode.KNOWLEDGE_DOCUMENT_STATE_CONFLICT);
        }
        dispatch(documentId);
        return get(projectId, documentId);
    }

    /**
     * 读取上传内容并执行空文件和双重大小校验。
     *
     * @param file 上传文件
     * @return 完整文件字节
     * @throws BusinessException 文件为空、声明大小或实际大小超过限制、读取失败时抛出
     */
    private byte[] readAndValidateSize(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.KNOWLEDGE_DOCUMENT_EMPTY);
        }
        if (file.getSize() > properties.maxFileSizeBytes()) {
            throw new BusinessException(ErrorCode.KNOWLEDGE_FILE_TOO_LARGE);
        }
        try {
            byte[] content = file.getBytes();
            if (content.length == 0) {
                throw new BusinessException(ErrorCode.KNOWLEDGE_DOCUMENT_EMPTY);
            }
            if (content.length > properties.maxFileSizeBytes()) {
                throw new BusinessException(ErrorCode.KNOWLEDGE_FILE_TOO_LARGE);
            }
            return content;
        } catch (IOException exception) {
            throw new BusinessException(ErrorCode.KNOWLEDGE_STORAGE_FAILED);
        }
    }

    /**
     * 将客户端文件名规范为单个、可展示且符合数据库长度限制的名称。
     *
     * @param originalFilename 客户端文件名
     * @return 去除路径和控制字符后的名称
     * @throws BusinessException 文件名为空或超过 255 个字符时抛出
     */
    private String normalizeFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "上传文件必须包含文件名");
        }
        String normalized = originalFilename.replace('\\', '/');
        normalized = normalized.substring(normalized.lastIndexOf('/') + 1)
                .replace("\r", "")
                .replace("\n", "")
                .strip();
        if (normalized.isBlank() || normalized.length() > 255) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "上传文件名为空或超过 255 个字符");
        }
        return normalized;
    }

    /**
     * 校验可选服务标识属于目标项目。
     *
     * @param projectId 项目唯一标识
     * @param serviceId 可选服务唯一标识
     * @throws BusinessException 服务不存在或项目归属不正确时抛出
     */
    private void validateServiceOwnership(UUID projectId, UUID serviceId) {
        if (serviceId != null && !repository.serviceBelongsToProject(projectId, serviceId)) {
            throw new BusinessException(ErrorCode.SERVICE_NOT_FOUND);
        }
    }

    /**
     * 把上传字节保存到原始文件存储。
     *
     * @param projectId 项目唯一标识
     * @param documentId 文档唯一标识
     * @param filename 规范文件名
     * @param content 文件字节
     * @return 文件存储结果
     * @throws BusinessException 文件系统写入失败时抛出
     */
    private StoredDocument saveFile(UUID projectId, UUID documentId, String filename, byte[] content) {
        try {
            return storage.save(
                    projectId,
                    documentId,
                    filename,
                    new ByteArrayInputStream(content));
        } catch (IOException exception) {
            log.error("知识文档原始文件保存失败，documentId={}", documentId, exception);
            throw new BusinessException(ErrorCode.KNOWLEDGE_STORAGE_FAILED);
        }
    }

    /**
     * 分发导入任务，并在队列不可用时保留原始文件和失败状态供后续重试。
     *
     * @param documentId 文档唯一标识
     * @throws BusinessException 队列拒绝或远程消息发送失败时抛出
     */
    private void dispatch(UUID documentId) {
        try {
            importQueue.publish(new KnowledgeImportCommand(documentId));
        } catch (RuntimeException exception) {
            log.error("知识文档导入任务分发失败，documentId={}", documentId, exception);
            repository.markFailed(documentId, "异步导入任务分发失败，请检查任务队列后重试");
            throw new BusinessException(ErrorCode.KNOWLEDGE_IMPORT_UNAVAILABLE);
        }
    }

    /**
     * 在元数据创建失败时尽力删除已经保存的孤立文件。
     *
     * @param storageKey 待回滚文件的相对存储键
     */
    private void rollbackStoredFile(String storageKey) {
        try {
            storage.delete(storageKey);
        } catch (IOException exception) {
            log.error("知识文档元数据创建失败后无法清理原始文件，storageKey={}", storageKey, exception);
        }
    }
}
