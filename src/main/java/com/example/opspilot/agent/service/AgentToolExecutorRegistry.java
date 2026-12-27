package com.example.opspilot.agent.service;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Agent 只读工具执行器注册表。
 */
@Component
public class AgentToolExecutorRegistry {

    private final Map<String, AgentToolExecutor> executors;

    public AgentToolExecutorRegistry(List<AgentToolExecutor> candidates) {
        Map<String, AgentToolExecutor> indexed = new HashMap<>();
        for (AgentToolExecutor candidate : candidates) {
            if (indexed.put(candidate.toolName(), candidate) != null) {
                throw new IllegalStateException("工具存在重复的 Agent 执行器：" + candidate.toolName());
            }
        }
        this.executors = Map.copyOf(indexed);
    }

    public AgentToolExecutor find(String toolName) {
        return executors.get(toolName);
    }
}
