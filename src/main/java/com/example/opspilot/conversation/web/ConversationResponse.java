package com.example.opspilot.conversation.web;

import com.example.opspilot.conversation.domain.Conversation;

import java.time.Instant;
import java.util.UUID;

/**
 * 会话元数据接口响应。
 *
 * @param id 会话唯一标识
 * @param projectId 所属项目标识
 * @param serviceId 可选服务标识
 * @param title 会话标题
 * @param archived 是否已经归档
 * @param createdAt 创建时间
 * @param updatedAt 最近活动时间
 */
public record ConversationResponse(
        UUID id,
        UUID projectId,
        UUID serviceId,
        String title,
        boolean archived,
        Instant createdAt,
        Instant updatedAt) {

    /**
     * 将内部会话快照转换为不暴露所有者字段的接口响应。
     *
     * @param conversation 内部会话
     * @return 会话响应
     */
    public static ConversationResponse from(Conversation conversation) {
        return new ConversationResponse(
                conversation.id(),
                conversation.projectId(),
                conversation.serviceId(),
                conversation.title(),
                conversation.archivedAt() != null,
                conversation.createdAt(),
                conversation.updatedAt());
    }
}
