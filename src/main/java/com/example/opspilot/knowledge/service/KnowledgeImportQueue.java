package com.example.opspilot.knowledge.service;

import com.example.opspilot.knowledge.domain.KnowledgeImportCommand;

/**
 * 知识文档异步导入任务分发接口。
 */
public interface KnowledgeImportQueue {

    /**
     * 分发一个文档导入命令。
     *
     * @param command 只包含文档稳定标识的导入命令
     * @throws RuntimeException 本地队列已满或远程消息发送失败时抛出
     */
    void publish(KnowledgeImportCommand command);
}
