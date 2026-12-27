package com.example.opspilot.tool;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.auth.service.ProjectAuthorizationService;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 工具权限守卫单元测试。
 *
 * <p>测试只读工具与需审批写工具使用不同权限，避免后续工具适配器把两类操作混为一谈。</p>
 */
class ToolAuthorizationServiceTests {

    /**
     * 验证拥有只读工具权限的用户可以执行只读工具。
     */
    @Test
    void shouldAllowReadOnlyToolWithMatchingPermission() {
        ProjectAuthorizationService projectAuthorization = mock(ProjectAuthorizationService.class);
        Authentication authentication = mock(Authentication.class);
        UUID projectId = UUID.randomUUID();
        when(projectAuthorization.hasPermission(
                authentication,
                projectId,
                PermissionCode.TOOL_READ_EXECUTE)).thenReturn(true);
        ToolAuthorizationService service = new ToolAuthorizationService(projectAuthorization);

        assertThatCode(() -> service.requirePermission(
                authentication,
                projectId,
                ToolOperationType.READ_ONLY)).doesNotThrowAnyException();
    }

    /**
     * 验证缺少写工具申请权限时返回统一权限不足错误。
     */
    @Test
    void shouldDenyWriteToolWithoutRequestPermission() {
        ProjectAuthorizationService projectAuthorization = mock(ProjectAuthorizationService.class);
        Authentication authentication = mock(Authentication.class);
        UUID projectId = UUID.randomUUID();
        ToolAuthorizationService service = new ToolAuthorizationService(projectAuthorization);

        assertThatThrownBy(() -> service.requirePermission(
                authentication,
                projectId,
                ToolOperationType.WRITE_REQUIRES_APPROVAL))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED));
    }
}
