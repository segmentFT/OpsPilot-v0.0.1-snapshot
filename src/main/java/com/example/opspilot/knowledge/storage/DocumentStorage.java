package com.example.opspilot.knowledge.storage;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/**
 * 知识库原始文件存储抽象。
 *
 * <p>业务服务只依赖存储键读写文件，后续可以在不修改导入流程的情况下替换为 MinIO 或 S3 实现。</p>
 */
public interface DocumentStorage {

    /**
     * 保存一个已经通过格式和大小校验的原始文件。
     *
     * @param projectId 所属项目唯一标识
     * @param documentId 文档唯一标识
     * @param originalFilename 原始文件名
     * @param content 文件内容流
     * @return 存储键、大小和校验摘要
     * @throws IOException 文件写入或摘要计算失败时抛出
     */
    StoredDocument save(
            UUID projectId,
            UUID documentId,
            String originalFilename,
            InputStream content) throws IOException;

    /**
     * 打开一个已经保存的原始文件。
     *
     * @param storageKey 数据库中保存的相对存储键
     * @return 由调用方负责关闭的文件输入流
     * @throws IOException 文件不存在、路径不安全或无法读取时抛出
     */
    InputStream open(String storageKey) throws IOException;

    /**
     * 删除指定存储键对应的原始文件。
     *
     * <p>该方法主要用于数据库元数据创建失败时回滚文件；目标不存在时视为删除成功。</p>
     *
     * @param storageKey 数据库中保存的相对存储键
     * @throws IOException 路径不安全或文件删除失败时抛出
     */
    void delete(String storageKey) throws IOException;
}
