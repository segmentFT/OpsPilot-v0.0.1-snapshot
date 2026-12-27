package com.example.opspilot.knowledge.config;

import com.example.opspilot.knowledge.domain.KnowledgeIndexMetadata;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 知识库模块基础设施配置。
 *
 * <p>该配置负责启用类型安全的属性绑定，并为默认本地导入模式提供有界工作线程池。</p>
 */
@Configuration
@EnableConfigurationProperties({KnowledgeProperties.class, KnowledgeSearchProperties.class})
public class KnowledgeConfiguration {

    /**
     * 根据当前配置创建可持久化的知识索引版本描述。
     *
     * @param properties 知识库和向量服务配置
     * @return 导入处理器每次提交索引时使用的稳定版本元数据
     */
    @Bean
    public KnowledgeIndexMetadata knowledgeIndexMetadata(KnowledgeProperties properties) {
        KnowledgeProperties.Embedding embedding = properties.embedding();
        return new KnowledgeIndexMetadata(
                embedding.effectiveModel(),
                embedding.version(),
                embedding.indexVersion());
    }

    /**
     * 创建知识库本地异步任务执行器。
     *
     * <p>线程池和队列均设置上限，防止大量文件同时上传时无限创建线程或持续占用内存。</p>
     *
     * @param properties 知识库配置
     * @return 专供知识库导入任务使用的执行器
     */
    @Bean("knowledgeImportTaskExecutor")
    public TaskExecutor knowledgeImportTaskExecutor(KnowledgeProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.localWorkerCount());
        executor.setMaxPoolSize(properties.localWorkerCount());
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("knowledge-import-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
