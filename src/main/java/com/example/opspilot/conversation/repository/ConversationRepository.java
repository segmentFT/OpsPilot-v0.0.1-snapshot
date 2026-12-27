package com.example.opspilot.conversation.repository;

import com.example.opspilot.conversation.domain.Conversation;
import com.example.opspilot.conversation.domain.ConversationMessage;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 会话和会话消息持久化接口。
 *
 * <p>服务层负责项目权限和会话所有权校验，仓储只负责稳定的数据库读写，
 * 这样可以避免把安全判断分散到多个 SQL 调用方。</p>
 */
public interface ConversationRepository {

    /**
     * 插入一个新的会话。
     *
     * @param conversation 待保存会话
     */
    void create(Conversation conversation);

    /**
     * 按会话标识查询会话。
     *
     * @param conversationId 会话标识
     * @return 会话存在时返回快照
     */
    Optional<Conversation> findById(UUID conversationId);

    /**
     * 查询用户在项目中最近创建或更新的会话。
     *
     * @param ownerId 会话创建者
     * @param projectId 项目标识
     * @param limit 最大返回数量
     * @return 按更新时间倒序排列的会话列表
     */
    List<Conversation> findRecentByOwnerAndProject(UUID ownerId, UUID projectId, int limit);

    /**
     * 写入一条会话消息。
     *
     * @param message 待写入消息
     */
    void appendMessage(ConversationMessage message);

    /**
     * 查询会话消息历史。
     *
     * @param conversationId 会话标识
     * @param limit 最大返回数量
     * @return 按创建时间正序排列的消息
     */
    List<ConversationMessage> findMessages(UUID conversationId, int limit);

    /**
     * 更新会话最近活动时间。
     *
     * @param conversationId 会话标识
     * @param updatedAt 最近活动时间
     */
    void touch(UUID conversationId, Instant updatedAt);

    /**
     * 更新会话标题。
     *
     * @param conversationId 会话标识
     * @param title 新标题
     * @param updatedAt 更新时间
     */
    void updateTitle(UUID conversationId, String title, Instant updatedAt);

    /**
     * 更新会话归档时间。
     *
     * @param conversationId 会话标识
     * @param archivedAt 归档时间；传入空值表示取消归档
     * @param updatedAt 更新时间
     */
    void updateArchive(UUID conversationId, Instant archivedAt, Instant updatedAt);

    /**
     * 将会话标记为软删除。
     *
     * @param conversationId 会话标识
     * @param deletedAt 删除时间
     * @param updatedAt 更新时间
     */
    void softDelete(UUID conversationId, Instant deletedAt, Instant updatedAt);
}
