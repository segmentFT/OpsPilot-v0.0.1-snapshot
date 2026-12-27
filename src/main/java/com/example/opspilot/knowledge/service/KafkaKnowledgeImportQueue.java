package com.example.opspilot.knowledge.service;

import com.example.opspilot.knowledge.config.KnowledgeProperties;
import com.example.opspilot.knowledge.domain.KnowledgeImportCommand;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 通过 Kafka 持久化分发知识文档导入任务的实现。
 */
@Component
@ConditionalOnProperty(prefix = "opspilot.knowledge", name = "import-mode", havingValue = "kafka")
public class KafkaKnowledgeImportQueue implements KnowledgeImportQueue {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final KnowledgeProperties properties;

    /**
     * 创建 Kafka 导入任务生产者。
     *
     * @param kafkaTemplate Spring Kafka 发送模板
     * @param objectMapper JSON 序列化器
     * @param properties 知识库配置
     */
    public KafkaKnowledgeImportQueue(
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            KnowledgeProperties properties) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    /**
     * 使用文档 UUID 作为消息键发送导入命令，并等待 Broker 确认。
     *
     * @param command 导入命令
     * @throws IllegalStateException 命令序列化失败、发送超时或 Broker 拒绝消息时抛出
     */
    @Override
    public void publish(KnowledgeImportCommand command) {
        try {
            String payload = objectMapper.writeValueAsString(command);
            kafkaTemplate.send(
                            properties.kafkaTopic(),
                            command.documentId().toString(),
                            payload)
                    .get(properties.kafkaSendTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("知识库导入命令序列化失败", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("知识库 Kafka 消息发送失败", exception);
        } catch (Exception exception) {
            throw new IllegalStateException("知识库 Kafka 消息发送失败", exception);
        }
    }
}
