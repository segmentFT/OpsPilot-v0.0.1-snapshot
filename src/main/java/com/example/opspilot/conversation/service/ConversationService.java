package com.example.opspilot.conversation.service;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.auth.service.ProjectAuthorizationService;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.conversation.domain.Conversation;
import com.example.opspilot.conversation.domain.ConversationMessage;
import com.example.opspilot.conversation.domain.ConversationMessageRole;
import com.example.opspilot.conversation.repository.ConversationRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 会话应用服务。
 *
 * <p>服务统一执行项目读取权限、会话所有权、消息长度和历史数量限制。Agent 同步接口
 * 与 SSE 接口都通过本服务写入用户消息和助手消息，保证两种交互方式的历史结构一致。</p>
 */
@Service
public class ConversationService {

    private static final int MAX_MESSAGE_LENGTH = 100_000;
    private static final int MAX_TITLE_LENGTH = 200;
    private static final int MAX_LIST_LIMIT = 100;
    private static final int DEFAULT_LIST_LIMIT = 20;

    private final ConversationRepository repository;
    private final ProjectAuthorizationService projectAuthorizationService;
    private final Clock clock;

    /**
     * 创建使用系统 UTC 时钟的会话服务。
     *
     * @param repository 会话仓储
     * @param projectAuthorizationService 项目权限服务
     */
    @Autowired
    public ConversationService(
            ConversationRepository repository,
            ProjectAuthorizationService projectAuthorizationService) {
        this(repository, projectAuthorizationService, Clock.systemUTC());
    }

    /**
     * 创建可注入业务时钟的会话服务，供时间边界测试使用。
     *
     * @param repository 会话仓储
     * @param projectAuthorizationService 项目权限服务
     * @param clock 业务时间来源
     */
    ConversationService(
            ConversationRepository repository,
            ProjectAuthorizationService projectAuthorizationService,
            Clock clock) {
        this.repository = repository;
        this.projectAuthorizationService = projectAuthorizationService;
        this.clock = clock;
    }

    /**
     * 打开已有会话或为当前用户创建新会话。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param serviceId 可选服务标识
     * @param conversationId 可选已有会话标识
     * @return 已校验访问边界的会话
     * @throws BusinessException 项目无读取权限、会话不存在或会话不属于当前用户时抛出
     */
    public Conversation open(
            Authentication authentication,
            UUID projectId,
            UUID serviceId,
            UUID conversationId) {
        requireProjectRead(authentication, projectId);
        UUID ownerId = projectAuthorizationService.currentUserId(authentication);
        if (conversationId == null) {
            Instant now = clock.instant();
            Conversation conversation = new Conversation(
                    UUID.randomUUID(), ownerId, projectId, serviceId, now, now);
            repository.create(conversation);
            return conversation;
        }
        Conversation conversation = repository.findById(conversationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CONVERSATION_NOT_FOUND));
        if (!projectId.equals(conversation.projectId()) || !ownerId.equals(conversation.ownerId())) {
            throw new BusinessException(ErrorCode.CONVERSATION_NOT_FOUND);
        }
        return conversation;
    }

    /**
     * 查询当前用户在项目中的最近会话。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param limit 最大返回数量
     * @return 会话列表
     */
    public List<Conversation> list(Authentication authentication, UUID projectId, Integer limit) {
        requireProjectRead(authentication, projectId);
        UUID ownerId = projectAuthorizationService.currentUserId(authentication);
        return repository.findRecentByOwnerAndProject(ownerId, projectId, normalizeLimit(limit));
    }

    /**
     * 查询当前用户拥有的会话消息。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param conversationId 会话标识
     * @param limit 最大消息数量
     * @return 会话消息列表
     */
    public List<ConversationMessage> messages(
            Authentication authentication,
            UUID projectId,
            UUID conversationId,
            Integer limit) {
        Conversation conversation = open(authentication, projectId, null, conversationId);
        return repository.findMessages(conversation.id(), normalizeLimit(limit));
    }

    /**
     * 追加一条用户消息。
     *
     * @param conversation 已通过权限校验的会话
     * @param content 用户问题正文
     * @return 新建的消息对象
     */
    public ConversationMessage appendUserMessage(Conversation conversation, String content) {
        ConversationMessage message = append(conversation, ConversationMessageRole.USER, content);
        if (conversation.title() == null || conversation.title().isBlank()) {
            String generatedTitle = content.trim();
            if (generatedTitle.length() > MAX_TITLE_LENGTH) {
                generatedTitle = generatedTitle.substring(0, MAX_TITLE_LENGTH);
            }
            repository.updateTitle(conversation.id(), generatedTitle, message.createdAt());
        }
        return message;
    }

    /**
     * 追加一条助手消息。
     *
     * @param conversation 已通过权限校验的会话
     * @param content Agent 最终回答
     * @return 新建的消息对象
     */
    public ConversationMessage appendAssistantMessage(Conversation conversation, String content) {
        return append(conversation, ConversationMessageRole.ASSISTANT, content);
    }

    /**
     * 按角色追加消息并刷新会话活动时间。
     *
     * @param conversation 目标会话
     * @param role 消息角色
     * @param content 消息正文
     * @return 新建消息
     */
    private ConversationMessage append(
            Conversation conversation,
            ConversationMessageRole role,
            String content) {
        if (content == null || content.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "会话消息不能为空");
        }
        if (conversation.archivedAt() != null || conversation.deletedAt() != null) {
            throw new BusinessException(ErrorCode.CONVERSATION_NOT_FOUND);
        }
        String normalized = content.trim();
        if (normalized.length() > MAX_MESSAGE_LENGTH) {
            throw new BusinessException(
                    ErrorCode.INVALID_REQUEST,
                    "会话消息长度不能超过 " + MAX_MESSAGE_LENGTH + " 个字符");
        }
        Instant now = clock.instant();
        ConversationMessage message = new ConversationMessage(
                UUID.randomUUID(), conversation.id(), role, normalized, now);
        repository.appendMessage(message);
        repository.touch(conversation.id(), now);
        return message;
    }

    /**
     * 校验当前用户对项目具有读取权限。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     */
    private void requireProjectRead(Authentication authentication, UUID projectId) {
        if (!projectAuthorizationService.hasPermission(
                authentication, projectId, PermissionCode.PROJECT_READ)) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }

    /**
     * 规范化历史查询数量，避免客户端提交过大的数据库 LIMIT。
     *
     * @param limit 客户端请求数量
     * @return 处于允许范围内的数量
     */
    private int normalizeLimit(Integer limit) {
        if (limit == null) {
            return DEFAULT_LIST_LIMIT;
        }
        if (limit < 1) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "查询数量必须大于 0");
        }
        return Math.min(limit, MAX_LIST_LIMIT);
    }

    /**
     * 修改会话标题或归档状态。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param conversationId 会话标识
     * @param title 可选新标题
     * @param archived 可选归档状态
     * @return 更新后的会话
     */
    public Conversation update(
            Authentication authentication,
            UUID projectId,
            UUID conversationId,
            String title,
            Boolean archived) {
        Conversation conversation = requireOwned(authentication, projectId, conversationId);
        Instant now = clock.instant();
        if (title != null) {
            repository.updateTitle(conversation.id(), normalizeTitle(title), now);
        }
        if (archived != null) {
            repository.updateArchive(conversation.id(), archived ? now : null, now);
        }
        return repository.findById(conversation.id()).orElseThrow(
                () -> new BusinessException(ErrorCode.CONVERSATION_NOT_FOUND));
    }

    /**
     * 以软删除方式删除会话及其可见性。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param conversationId 会话标识
     */
    public void delete(Authentication authentication, UUID projectId, UUID conversationId) {
        Conversation conversation = requireOwned(authentication, projectId, conversationId);
        Instant now = clock.instant();
        repository.softDelete(conversation.id(), now, now);
    }

    /**
     * 校验当前用户对会话拥有修改权限。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param conversationId 会话标识
     * @return 已确认归属的会话
     */
    private Conversation requireOwned(
            Authentication authentication,
            UUID projectId,
            UUID conversationId) {
        requireProjectRead(authentication, projectId);
        UUID ownerId = projectAuthorizationService.currentUserId(authentication);
        Conversation conversation = repository.findById(conversationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CONVERSATION_NOT_FOUND));
        if (!projectId.equals(conversation.projectId()) || !ownerId.equals(conversation.ownerId())) {
            throw new BusinessException(ErrorCode.CONVERSATION_NOT_FOUND);
        }
        return conversation;
    }

    /**
     * 规范化会话标题并限制其长度。
     *
     * @param title 原始标题
     * @return 去除首尾空白后的标题
     */
    private String normalizeTitle(String title) {
        String normalized = title.trim();
        if (normalized.isEmpty() || normalized.length() > MAX_TITLE_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST,
                    "会话标题长度必须在 1 到 " + MAX_TITLE_LENGTH + " 个字符之间");
        }
        return normalized;
    }
}
