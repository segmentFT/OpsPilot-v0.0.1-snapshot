package com.example.opspilot.knowledge.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;

/**
 * 知识库导入流程的集中配置。
 *
 * <p>配置覆盖文件存储、大小限制、文本切分、异步任务和向量服务参数。所有数值都会在应用启动时校验，
 * 避免错误配置在处理文档过程中才暴露。</p>
 *
 * @param storageRoot 原始文件的本地存储根目录
 * @param maxFileSizeBytes 单个上传文件允许的最大字节数
 * @param chunkMaxCharacters 单个文本块允许的最大字符数
 * @param chunkOverlapCharacters 相邻文本块之间保留的重叠字符数
 * @param importMode 异步任务分发模式，可选 {@code local} 或 {@code kafka}
 * @param localWorkerCount 本地异步模式的工作线程数
 * @param kafkaTopic Kafka 导入任务主题
 * @param kafkaGroupId Kafka 消费组标识
 * @param kafkaSendTimeout Kafka 生产者等待发送确认的最长时间
 * @param embedding 向量生成服务配置
 */
@ConfigurationProperties(prefix = "opspilot.knowledge")
public record KnowledgeProperties(
        Path storageRoot,
        long maxFileSizeBytes,
        int chunkMaxCharacters,
        int chunkOverlapCharacters,
        String importMode,
        int localWorkerCount,
        String kafkaTopic,
        String kafkaGroupId,
        Duration kafkaSendTimeout,
        Embedding embedding) {

    /**
     * 校验知识库配置之间的约束关系。
     *
     * @throws IllegalArgumentException 路径为空、数值越界或模式名称不受支持时抛出
     */
    public KnowledgeProperties {
        if (storageRoot == null) {
            throw new IllegalArgumentException("知识库文件存储目录不能为空");
        }
        if (maxFileSizeBytes <= 0) {
            throw new IllegalArgumentException("知识库文件大小限制必须大于 0");
        }
        if (chunkMaxCharacters < 100) {
            throw new IllegalArgumentException("知识库文本块最大字符数不能小于 100");
        }
        if (chunkOverlapCharacters < 0 || chunkOverlapCharacters >= chunkMaxCharacters) {
            throw new IllegalArgumentException("知识库文本块重叠字符数必须小于最大字符数");
        }
        if (!"local".equalsIgnoreCase(importMode) && !"kafka".equalsIgnoreCase(importMode)) {
            throw new IllegalArgumentException("知识库导入模式只能是 local 或 kafka");
        }
        if (localWorkerCount <= 0) {
            throw new IllegalArgumentException("知识库本地工作线程数必须大于 0");
        }
        if (kafkaTopic == null || kafkaTopic.isBlank() || kafkaGroupId == null || kafkaGroupId.isBlank()) {
            throw new IllegalArgumentException("知识库 Kafka 主题和消费组不能为空");
        }
        if (kafkaSendTimeout == null || kafkaSendTimeout.isNegative() || kafkaSendTimeout.isZero()) {
            throw new IllegalArgumentException("知识库 Kafka 发送超时时间必须大于 0");
        }
        if (embedding == null) {
            throw new IllegalArgumentException("知识库向量服务配置不能为空");
        }
    }

    /**
     * 向量生成服务配置。
     *
     * @param mode 向量实现模式，可选 {@code hashing} 或 {@code openai-compatible}
     * @param dimensions 向量维度，必须与数据库 vector 字段维度一致
     * @param batchSize 单次提交给向量服务的最大文本数量
     * @param baseUrl OpenAI 兼容接口的基础地址
     * @param apiKey OpenAI 兼容接口访问密钥
     * @param model OpenAI 兼容接口使用的向量模型名称
     * @param version 向量模型或部署配置版本，用于区分同名模型产生的不同向量空间
     * @param indexVersion 分块、清洗和检索规则版本，用于识别需要重建的旧索引
     */
    public record Embedding(
            String mode,
            int dimensions,
            int batchSize,
            String baseUrl,
            String apiKey,
            String model,
            String version,
            String indexVersion) {

        /**
         * 校验向量服务配置。
         *
         * @throws IllegalArgumentException 维度、批次或模式配置无效时抛出
         */
        public Embedding {
            if (!"hashing".equalsIgnoreCase(mode) && !"openai-compatible".equalsIgnoreCase(mode)) {
                throw new IllegalArgumentException("知识库向量模式只能是 hashing 或 openai-compatible");
            }
            if (dimensions != 1536) {
                throw new IllegalArgumentException("当前数据库结构要求知识库向量维度为 1536");
            }
            if (batchSize <= 0) {
                throw new IllegalArgumentException("知识库向量批次大小必须大于 0");
            }
            if (model == null || model.isBlank()) {
                throw new IllegalArgumentException("知识库向量模型名称不能为空");
            }
            if (version == null || version.isBlank() || version.length() > 100) {
                throw new IllegalArgumentException("知识库向量模型版本不能为空且不能超过 100 个字符");
            }
            if (indexVersion == null || indexVersion.isBlank() || indexVersion.length() > 100) {
                throw new IllegalArgumentException("知识库索引版本不能为空且不能超过 100 个字符");
            }
        }

        /**
         * 返回实际写入索引元数据的模型标识。
         *
         * <p>开发哈希向量与远程 Embedding 向量属于不同的向量空间，不能因为配置文件里保留了
         * 远程模型默认名称，就把哈希向量错误标记成该远程模型。</p>
         *
         * @return 哈希实现的稳定算法名称，或远程 Embedding 模型名称
         */
        public String effectiveModel() {
            return "hashing".equalsIgnoreCase(mode)
                    ? "hashing-character-ngram"
                    : model;
        }
    }
}
