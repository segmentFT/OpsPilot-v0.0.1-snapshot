package com.example.opspilot.conversation.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 会话中的一条不可变消息。
 *
 * @param id 消息唯一标识
 * @param conversationId 所属会话标识
 * @param role 消息角色
 * @param content 消息正文或安全摘要
 * @param createdAt 消息创建时间
 */
public record ConversationMessage(
        UUID id,
        UUID conversationId,
        ConversationMessageRole role,
        String content,
        Instant createdAt) {
}
