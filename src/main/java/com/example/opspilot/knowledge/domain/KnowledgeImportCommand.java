package com.example.opspilot.knowledge.domain;

import java.util.UUID;

/**
 * 知识文档异步导入命令。
 *
 * <p>消息只携带稳定标识，不携带文件内容、密钥或用户凭据。消费者会从数据库和文件存储重新读取权威数据。</p>
 *
 * @param documentId 待处理文档唯一标识
 */
public record KnowledgeImportCommand(UUID documentId) {
}
