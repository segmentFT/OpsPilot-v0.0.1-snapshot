package com.example.opspilot.conversation.web;

import com.example.opspilot.conversation.domain.ConversationMessage;
import com.example.opspilot.conversation.domain.ConversationMessageRole;

import java.time.Instant;
import java.util.UUID;

/**
 * 会话消息接口响应。
 *
 * @param id 消息唯一标识
 * @param conversationId 会话标识
 * @param role 消息角色
 * @param content 消息正文
 * @param createdAt 创建时间
 */
public record ConversationMessageResponse(
        UUID id,
        UUID conversationId,
        ConversationMessageRole role,
        String content,
        Instant createdAt) {

    /**
     * 将内部消息转换为接口响应。
     *
     * @param message 内部消息
     * @return 消息响应
     */
    public static ConversationMessageResponse from(ConversationMessage message) {
        return new ConversationMessageResponse(
                message.id(),
                message.conversationId(),
                message.role(),
                message.content(),
                message.createdAt());
    }
}
