package com.example.opspilot.tool.service;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.tool.ToolOperationType;
import com.example.opspilot.tool.domain.ToolDefinition;
import com.example.opspilot.tool.domain.ToolRiskLevel;
import com.example.opspilot.tool.repository.ToolDefinitionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 工具注册中心应用服务单元测试。
 *
 * <p>测试重点覆盖工具元数据安全约束、幂等注册和调用参数校验，避免把不安全的工具定义
 * 或未经校验的模型参数交给后续执行适配器。</p>
 */
class ToolRegistryServiceTests {

    private ToolDefinitionRepository repository;
    private ToolRegistryService service;

    /**
     * 为每个测试创建独立的仓储替身和 JSON Schema 校验器。
     */
    @BeforeEach
    void setUp() {
        repository = mock(ToolDefinitionRepository.class);
        service = new ToolRegistryService(
                repository,
                new ToolParameterSchemaValidator(new ObjectMapper()));
    }

    /**
     * 验证注册会规范化名称、校验 Schema，并将定义保存到仓储。
     */
    @Test
    void shouldNormalizeNameAndSaveToolDefinition() {
        ToolDefinition candidate = definition(
                " Log.Search ",
                ToolOperationType.READ_ONLY,
                PermissionCode.TOOL_READ_EXECUTE,
                ToolRiskLevel.LOW,
                true,
                readSchema());
        ToolDefinition persisted = definition(
                "log.search",
                ToolOperationType.READ_ONLY,
                PermissionCode.TOOL_READ_EXECUTE,
                ToolRiskLevel.LOW,
                true,
                readSchema());
        when(repository.findByName("log.search"))
                .thenReturn(Optional.empty(), Optional.of(persisted));

        ToolDefinition registered = service.register(candidate);

        assertThat(registered.name()).isEqualTo("log.search");
        verify(repository).save(org.mockito.ArgumentMatchers.argThat(saved ->
                saved.name().equals("log.search")
                        && saved.inputSchema().contains("additionalProperties")));
    }

    /**
     * 验证写操作不能伪装成只读权限，避免后续适配器绕过审批权限边界。
     */
    @Test
    void shouldRejectMismatchedPermission() {
        ToolDefinition candidate = definition(
                "incident.create",
                ToolOperationType.WRITE_REQUIRES_APPROVAL,
                PermissionCode.TOOL_READ_EXECUTE,
                ToolRiskLevel.HIGH,
                true,
                readSchema());

        assertThatThrownBy(() -> service.register(candidate))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.TOOL_DEFINITION_INVALID));
    }

    /**
     * 验证低风险等级的写工具会被拒绝，确保需要审批的操作具备明显的风险标识。
     */
    @Test
    void shouldRejectLowRiskWriteTool() {
        ToolDefinition candidate = definition(
                "incident.create",
                ToolOperationType.WRITE_REQUIRES_APPROVAL,
                PermissionCode.TOOL_WRITE_REQUEST,
                ToolRiskLevel.LOW,
                true,
                readSchema());

        assertThatThrownBy(() -> service.register(candidate))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.TOOL_DEFINITION_INVALID));
    }

    /**
     * 验证启用工具的必填参数和未知字段会按照注册 Schema 进行校验。
     */
    @Test
    void shouldValidateInvocationArguments() {
        ToolDefinition definition = definition(
                "log.search",
                ToolOperationType.READ_ONLY,
                PermissionCode.TOOL_READ_EXECUTE,
                ToolRiskLevel.LOW,
                true,
                readSchema());
        when(repository.findByName("log.search")).thenReturn(Optional.of(definition));

        assertThat(service.validateInvocation(
                "LOG.SEARCH",
                Map.of("service", "payment", "keyword", "502"))).isEqualTo(definition);

        assertThatThrownBy(() -> service.validateInvocation(
                        "log.search",
                        Map.of("service", "payment")))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.TOOL_INVOCATION_INVALID));

        assertThatThrownBy(() -> service.validateInvocation(
                        "log.search",
                        Map.of("service", "payment", "keyword", "502", "unsafe", "x")))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.TOOL_INVOCATION_INVALID));
    }

    /**
     * 验证停用工具不能被调用。
     */
    @Test
    void shouldRejectDisabledTool() {
        ToolDefinition definition = definition(
                "log.search",
                ToolOperationType.READ_ONLY,
                PermissionCode.TOOL_READ_EXECUTE,
                ToolRiskLevel.LOW,
                false,
                readSchema());
        when(repository.findByName("log.search")).thenReturn(Optional.of(definition));

        assertThatThrownBy(() -> service.validateInvocation(
                        "log.search",
                        Map.of("service", "payment", "keyword", "502")))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.TOOL_DISABLED));
    }

    /**
     * 构造工具定义测试对象。
     *
     * @param name 工具名称
     * @param operationType 操作类型
     * @param permission 所需权限
     * @param riskLevel 风险等级
     * @param enabled 是否启用
     * @param schema 输入参数 Schema
     * @return 工具定义
     */
    private ToolDefinition definition(
            String name,
            ToolOperationType operationType,
            PermissionCode permission,
            ToolRiskLevel riskLevel,
            boolean enabled,
            String schema) {
        Instant now = Instant.now();
        return new ToolDefinition(
                UUID.randomUUID(),
                name,
                "工具",
                "测试工具",
                schema,
                operationType,
                permission,
                riskLevel,
                5000,
                enabled,
                now,
                now);
    }

    /**
     * 创建日志查询工具使用的参数 Schema。
     *
     * @return JSON Schema 文本
     */
    private String readSchema() {
        return """
                {
                  "type":"object",
                  "properties":{
                    "service":{"type":"string","minLength":1,"maxLength":100},
                    "keyword":{"type":"string","minLength":1,"maxLength":200}
                  },
                  "required":["service","keyword"],
                  "additionalProperties":false
                }
                """;
    }
}
