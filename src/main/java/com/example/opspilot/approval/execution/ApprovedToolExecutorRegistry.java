package com.example.opspilot.approval.execution;

import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 获批写工具执行器注册表。
 *
 * <p>应用启动时检查执行器名称是否重复，避免同一个工具在不同节点或配置下出现不确定执行逻辑。</p>
 */
@Component
public class ApprovedToolExecutorRegistry {

    private final Map<String, ApprovedToolExecutor> executors;

    /**
     * 从 Spring 容器发现全部获批工具执行器并建立不可变索引。
     *
     * @param candidates Spring 容器中的执行器列表
     * @throws IllegalStateException 多个执行器声明相同工具名称时抛出
     */
    public ApprovedToolExecutorRegistry(List<ApprovedToolExecutor> candidates) {
        Map<String, ApprovedToolExecutor> indexed = new HashMap<>();
        for (ApprovedToolExecutor candidate : candidates) {
            ApprovedToolExecutor previous = indexed.put(candidate.toolName(), candidate);
            if (previous != null) {
                throw new IllegalStateException("工具存在重复的获批执行器：" + candidate.toolName());
            }
        }
        this.executors = Map.copyOf(indexed);
    }

    /**
     * 获取指定工具的获批执行器。
     *
     * @param toolName 工具稳定名称
     * @return 对应执行器
     * @throws BusinessException 当前部署没有提供执行器时抛出
     */
    public ApprovedToolExecutor require(String toolName) {
        ApprovedToolExecutor executor = executors.get(toolName);
        if (executor == null) {
            throw new BusinessException(ErrorCode.APPROVAL_EXECUTOR_NOT_FOUND);
        }
        return executor;
    }
}
