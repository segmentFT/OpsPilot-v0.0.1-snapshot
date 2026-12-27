package com.example.opspilot.conversation.service;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.auth.service.ProjectAuthorizationService;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.conversation.domain.Conversation;
import com.example.opspilot.conversation.domain.ConversationMessage;
import com.example.opspilot.conversation.domain.ConversationMessageRole;
import com.example.opspilot.conversation.repository.ConversationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 会话服务单元测试。
 *
 * <p>测试重点是项目权限、会话所有权以及消息写入后的活动时间刷新。</p>
 */
class ConversationServiceTests {

    /**
     * 验证打开新会话后可以追加用户消息并刷新会话时间。
     */
    @Test
    void createsConversationAndAppendsUserMessage() {
        ConversationRepository repository = mock(ConversationRepository.class);
        ProjectAuthorizationService authorizationService = mock(ProjectAuthorizationService.class);
        Authentication authentication = mock(Authentication.class);
        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant now = Instant.parse("2026-11-23T00:00:00Z");
        when(authorizationService.hasPermission(authentication, projectId, PermissionCode.PROJECT_READ))
                .thenReturn(true);
        when(authorizationService.currentUserId(authentication)).thenReturn(userId);
        ConversationService service = new ConversationService(
                repository,
                authorizationService,
                Clock.fixed(now, ZoneOffset.UTC));

        Conversation conversation = service.open(authentication, projectId, null, null);
        ConversationMessage message = service.appendUserMessage(conversation, "支付服务出现 502");

        assertThat(conversation.ownerId()).isEqualTo(userId);
        assertThat(message.role()).isEqualTo(ConversationMessageRole.USER);
        assertThat(message.content()).isEqualTo("支付服务出现 502");
        verify(repository).create(conversation);
        verify(repository).appendMessage(message);
        verify(repository).touch(conversation.id(), now);
    }

    /**
     * 验证没有项目读取权限时不会创建会话。
     */
    @Test
    void rejectsConversationWhenProjectIsNotReadable() {
        ConversationRepository repository = mock(ConversationRepository.class);
        ProjectAuthorizationService authorizationService = mock(ProjectAuthorizationService.class);
        Authentication authentication = mock(Authentication.class);
        UUID projectId = UUID.randomUUID();
        when(authorizationService.hasPermission(authentication, projectId, PermissionCode.PROJECT_READ))
                .thenReturn(false);
        ConversationService service = new ConversationService(
                repository,
                authorizationService,
                Clock.systemUTC());

        assertThatThrownBy(() -> service.open(authentication, projectId, null, null))
                .isInstanceOf(BusinessException.class)
                .hasMessage("没有执行该操作的权限");
    }
}
