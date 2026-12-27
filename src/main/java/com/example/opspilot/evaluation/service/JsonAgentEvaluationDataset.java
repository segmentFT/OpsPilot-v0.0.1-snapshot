package com.example.opspilot.evaluation.service;

import com.example.opspilot.evaluation.config.EvaluationProperties;
import com.example.opspilot.evaluation.domain.EvaluationCase;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * 从 JSON 资源加载版本化 Agent 评测集的实现。
 *
 * <p>资源在首次读取时解析并缓存为不可变列表。这样每次评测不会重复读取文件，同时避免运行中
 * 评测集被外部修改。应用启动后如果资源无法读取，评测接口会明确失败，而不会悄悄运行空题集。</p>
 */
@Component
public class JsonAgentEvaluationDataset implements AgentEvaluationDataset {

    private static final String DATASET_VERSION = "v1.0";

    private final ObjectMapper objectMapper;
    private final ResourceLoader resourceLoader;
    private final EvaluationProperties properties;
    private volatile List<EvaluationCase> cachedCases;

    /**
     * 创建 JSON 评测集读取器。
     *
     * @param objectMapper Spring 管理的 JSON 映射器
     * @param resourceLoader 用于读取 classpath 或文件系统资源
     * @param properties 评测集位置配置
     */
    public JsonAgentEvaluationDataset(
            ObjectMapper objectMapper,
            ResourceLoader resourceLoader,
            EvaluationProperties properties) {
        this.objectMapper = objectMapper;
        this.resourceLoader = resourceLoader;
        this.properties = properties;
    }

    /**
     * 返回缓存的不可变题目列表。
     *
     * @return 当前评测集全部题目
     * @throws IllegalStateException 资源不存在、格式错误或题目列表为空时抛出
     */
    @Override
    public List<EvaluationCase> cases() {
        List<EvaluationCase> current = cachedCases;
        if (current == null) {
            synchronized (this) {
                current = cachedCases;
                if (current == null) {
                    current = loadCases();
                    cachedCases = current;
                }
            }
        }
        return current;
    }

    /**
     * 返回固定的资源版本号。
     *
     * <p>题目内容变更时应同步提升该版本，确保评测报告不会被误解为同一套基准。</p>
     *
     * @return 评测集版本
     */
    @Override
    public String version() {
        return DATASET_VERSION;
    }

    /**
     * 读取并校验评测集 JSON。
     *
     * @return 不可修改的评测题目列表
     */
    private List<EvaluationCase> loadCases() {
        Resource resource = resourceLoader.getResource(properties.datasetResource());
        if (!resource.exists()) {
            throw new IllegalStateException("评测集资源不存在：" + properties.datasetResource());
        }
        try (InputStream inputStream = resource.getInputStream()) {
            List<EvaluationCase> loaded = objectMapper.readValue(
                    inputStream,
                    new TypeReference<List<EvaluationCase>>() {
                    });
            if (loaded == null || loaded.isEmpty()) {
                throw new IllegalStateException("评测集不能为空");
            }
            return List.copyOf(loaded);
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof IllegalStateException illegalStateException) {
                throw illegalStateException;
            }
            throw new IllegalStateException("评测集 JSON 无法读取或解析", exception);
        }
    }
}
