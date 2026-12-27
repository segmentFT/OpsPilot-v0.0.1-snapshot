package com.example.opspilot.knowledge.service;

import com.example.opspilot.knowledge.domain.KnowledgeImportCommand;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Kafka 知识文档导入命令消费者。
 */
@Component
@ConditionalOnProperty(prefix = "opspilot.knowledge", name = "import-mode", havingValue = "kafka")
public class KafkaKnowledgeImportListener {

    private final ObjectMapper objectMapper;
    private final KnowledgeImportProcessor processor;

    /**
     * 创建 Kafka 导入任务消费者。
     *
     * @param objectMapper JSON 反序列化器
     * @param processor 文档导入处理器
     */
    public KafkaKnowledgeImportListener(ObjectMapper objectMapper, KnowledgeImportProcessor processor) {
        this.objectMapper = objectMapper;
        this.processor = processor;
    }

    /**
     * 解析 Kafka 消息并交给具有幂等领取机制的处理器。
     *
     * @param payload JSON 导入命令
     * @throws IllegalArgumentException 消息结构无效时抛出，使 Kafka 错误处理器能够记录并处理坏消息
     */
    @KafkaListener(
            topics = "${opspilot.knowledge.kafka-topic}",
            groupId = "${opspilot.knowledge.kafka-group-id}")
    public void consume(String payload) {
        try {
            KnowledgeImportCommand command = objectMapper.readValue(payload, KnowledgeImportCommand.class);
            if (command == null || command.documentId() == null) {
                throw new IllegalArgumentException("知识库导入命令缺少文档标识");
            }
            processor.process(command);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("知识库导入命令不是合法 JSON", exception);
        }
    }
}
