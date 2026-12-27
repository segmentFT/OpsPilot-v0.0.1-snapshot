package com.example.opspilot.agent.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.support.ContextPropagatingTaskDecorator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Agent 流式响应线程池配置。
 *
 * <p>SSE 请求在后台线程执行检索和模型调用，避免占用 Servlet 请求线程；线程池使用有限队列，
 * 当系统过载时由服务层快速返回错误事件，而不是无限创建线程。</p>
 */
@Configuration
public class AgentStreamingConfiguration {

    /**
     * 创建 Agent 流式执行线程池。
     *
     * @return 可复用的后台任务执行器
     */
    @Bean(name = "agentStreamingTaskExecutor")
    public ThreadPoolTaskExecutor agentStreamingTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("agent-stream-");
        /*
         * 在提交任务时捕获 Micrometer Context，并在后台线程执行期间恢复。
         * 这样 HTTP 请求跨度、traceId 和 MDC 日志字段会继续传递到 RAG、模型和工具子跨度。
         */
        executor.setTaskDecorator(new ContextPropagatingTaskDecorator());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.initialize();
        return executor;
    }
}
