package com.example.opspilot.tool.service;

import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 工具输入参数 JSON Schema 校验器单元测试。
 */
class ToolParameterSchemaValidatorTests {

    private final ToolParameterSchemaValidator validator =
            new ToolParameterSchemaValidator(new ObjectMapper());

    /**
     * 验证不支持的根类型会在注册阶段被拒绝。
     */
    @Test
    void shouldRejectNonObjectRootSchema() {
        assertThatThrownBy(() -> validator.normalizeAndValidateSchema("{\"type\":\"string\"}"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        org.assertj.core.api.Assertions.assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.TOOL_SCHEMA_INVALID));
    }

    /**
     * 验证校验器不会静默忽略未实现的 Schema 关键字。
     */
    @Test
    void shouldRejectUnsupportedSchemaKeyword() {
        assertThatThrownBy(() -> validator.normalizeAndValidateSchema(
                        "{\"type\":\"object\",\"pattern\":\".*\"}"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        org.assertj.core.api.Assertions.assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.TOOL_SCHEMA_INVALID));
    }

    /**
     * 验证字符串长度超过 Schema 上限时拒绝工具调用。
     */
    @Test
    void shouldRejectArgumentOutsideStringLength() {
        String schema = """
                {
                  "type":"object",
                  "properties":{"keyword":{"type":"string","maxLength":3}},
                  "required":["keyword"],
                  "additionalProperties":false
                }
                """;
        validator.normalizeAndValidateSchema(schema);

        assertThatThrownBy(() -> validator.validateArguments(schema, Map.of("keyword", "502-error")))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        org.assertj.core.api.Assertions.assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.TOOL_INVOCATION_INVALID));
    }
}
