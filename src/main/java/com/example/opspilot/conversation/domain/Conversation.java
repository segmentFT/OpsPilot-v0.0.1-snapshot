package com.example.opspilot.conversation.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 故障排查会话的持久化快照。
 *
 * <p>会话属于一个项目和一个创建者。创建者关系用于限制普通用户只能读取自己的
 * 会话；项目管理员仍然可以通过项目权限查看项目范围内的会话元数据。</p>
 *
 * @param id 会话唯一标识
 * @param ownerId 创建会话的用户标识
 * @param projectId 所属项目标识
 * @param serviceId 可选的服务范围标识
 * @param createdAt 创建时间
 * @param updatedAt 最近一次写入消息的时间
 * @param title 会话标题；首次写入用户问题时可以自动生成
 * @param archivedAt 归档时间；为空表示会话仍处于活跃状态
 * @param deletedAt 软删除时间；为空表示会话仍可被查询
 */
public record Conversation(
        UUID id,
        UUID ownerId,
        UUID projectId,
        UUID serviceId,
        Instant createdAt,
        Instant updatedAt,
        String title,
        Instant archivedAt,
        Instant deletedAt) {

    /**
     * 保留基础会话创建方可以使用的六参数构造方法。
     *
     * <p>标题、归档和软删除字段属于后续扩展，因此使用默认值兼容已有调用方和测试夹具。</p>
     *
     * @param id 会话唯一标识
     * @param ownerId 创建会话的用户标识
     * @param projectId 所属项目标识
     * @param serviceId 可选服务标识
     * @param createdAt 创建时间
     * @param updatedAt 最近活动时间
     */
    public Conversation(
            UUID id,
            UUID ownerId,
            UUID projectId,
            UUID serviceId,
            Instant createdAt,
            Instant updatedAt) {
        this(id, ownerId, projectId, serviceId, createdAt, updatedAt, null, null, null);
    }
}
