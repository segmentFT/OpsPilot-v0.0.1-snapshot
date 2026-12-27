package com.example.opspilot.knowledge.service;

import com.example.opspilot.knowledge.domain.KnowledgeImportCommand;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;

/**
 * 使用应用内有界线程池分发知识文档导入任务的默认实现。
 *
 * <p>该模式便于本地开发和单机演示；多实例生产部署应切换到 Kafka 模式以获得持久消息和消费者扩展能力。</p>
 */
@Component
@ConditionalOnProperty(
        prefix = "opspilot.knowledge",
        name = "import-mode",
        havingValue = "local",
        matchIfMissing = true)
public class LocalKnowledgeImportQueue implements KnowledgeImportQueue {

    private final TaskExecutor taskExecutor;
    private final KnowledgeImportProcessor processor;

    /**
     * 创建本地异步任务分发器。
     *
     * @param taskExecutor 知识库专用有界执行器
     * @param processor 文档导入处理器
     */
    public LocalKnowledgeImportQueue(
            @Qualifier("knowledgeImportTaskExecutor") TaskExecutor taskExecutor,
            KnowledgeImportProcessor processor) {
        this.taskExecutor = taskExecutor;
        this.processor = processor;
    }

    /**
     * 将导入任务提交给后台线程池。
     *
     * @param command 导入命令
     */
    @Override
    public void publish(KnowledgeImportCommand command) {
        taskExecutor.execute(() -> processor.process(command));
    }
}
