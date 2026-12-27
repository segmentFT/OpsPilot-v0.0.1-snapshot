package com.example.opspilot.tool.service;

import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * 工具输入参数 JSON Schema 校验器。
 *
 * <p>注册中心只支持一个有意收敛的 JSON Schema 子集：对象、必填字段、属性类型、字符串长度、
 * 数值范围和数组长度。收敛 Schema 能够避免把任意脚本、表达式或模型生成的复杂 Schema
 * 直接传给后续工具适配器，参数校验也可以在不引入额外执行引擎的情况下保持确定性。</p>
 */
@Component
public class ToolParameterSchemaValidator {

    private static final Set<String> SUPPORTED_KEYWORDS = Set.of(
            "type",
            "properties",
            "required",
            "additionalProperties",
            "items",
            "minLength",
            "maxLength",
            "minItems",
            "maxItems",
            "minimum",
            "maximum");

    private final ObjectMapper objectMapper;

    /**
     * 创建工具参数 Schema 校验器。
     *
     * @param objectMapper Spring Boot 提供的 JSON 映射器
     */
    public ToolParameterSchemaValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 校验工具定义中的 Schema 文本，并返回规范化后的 JSON 文本。
     *
     * @param schemaText JSON Schema 文本
     * @return 去除无关空白后的 JSON Schema 文本
     * @throws BusinessException Schema 不是支持的安全子集时抛出
     */
    public String normalizeAndValidateSchema(String schemaText) {
        if (schemaText == null || schemaText.isBlank()) {
            throw new BusinessException(ErrorCode.TOOL_SCHEMA_INVALID, "工具参数 Schema 不能为空");
        }
        try {
            JsonNode schema = objectMapper.readTree(schemaText);
            validateSchemaNode(schema, "$", true);
            return objectMapper.writeValueAsString(schema);
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException(ErrorCode.TOOL_SCHEMA_INVALID, "工具参数 Schema 必须是合法 JSON");
        }
    }

    /**
     * 根据工具注册时保存的 Schema 校验一次实际调用参数。
     *
     * @param schemaText 工具输入参数 JSON Schema 文本
     * @param arguments Agent 准备传给工具适配器的参数
     * @throws BusinessException 参数缺失、类型错误或超出边界时抛出
     */
    public void validateArguments(String schemaText, Map<String, Object> arguments) {
        try {
            JsonNode schema = objectMapper.readTree(schemaText);
            JsonNode value = objectMapper.valueToTree(arguments == null ? Map.of() : arguments);
            validateValue(schema, value, "$", ErrorCode.TOOL_INVOCATION_INVALID);
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException(ErrorCode.TOOL_INVOCATION_INVALID, "工具参数无法解析");
        }
    }

    /**
     * 校验 Schema 节点的结构和允许字段。
     *
     * @param schema Schema 节点
     * @param path Schema 节点路径
     * @param root 是否为根对象 Schema
     * @throws BusinessException Schema 结构不受支持时抛出
     */
    private void validateSchemaNode(JsonNode schema, String path, boolean root) {
        if (schema == null || !schema.isObject()) {
            throw invalidSchema(path + " 必须是 JSON 对象");
        }
        Iterator<String> fieldNames = schema.fieldNames();
        while (fieldNames.hasNext()) {
            String fieldName = fieldNames.next();
            if (!SUPPORTED_KEYWORDS.contains(fieldName)) {
                throw invalidSchema(path + " 包含不支持的 Schema 字段: " + fieldName);
            }
        }
        JsonNode type = schema.get("type");
        if (type == null || !type.isTextual() || !supportedType(type.asText())) {
            throw invalidSchema(path + ".type 必须是受支持的类型");
        }
        if (root && !"object".equals(type.asText())) {
            throw invalidSchema("根 Schema 的 type 必须是 object");
        }

        JsonNode required = schema.get("required");
        if (required != null) {
            if (!required.isArray()) {
                throw invalidSchema(path + ".required 必须是字符串数组");
            }
            for (JsonNode requiredName : required) {
                if (!requiredName.isTextual() || requiredName.asText().isBlank()) {
                    throw invalidSchema(path + ".required 只能包含非空字符串");
                }
            }
        }

        JsonNode properties = schema.get("properties");
        if ("object".equals(type.asText()) && properties != null) {
            if (!properties.isObject()) {
                throw invalidSchema(path + ".properties 必须是 JSON 对象");
            }
            Iterator<Map.Entry<String, JsonNode>> fields = properties.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                validateSchemaNode(field.getValue(), path + ".properties." + field.getKey(), false);
            }
        }
        if (required != null) {
            if (properties == null || !properties.isObject()) {
                throw invalidSchema(path + ".required 中的字段必须在 properties 中定义");
            }
            for (JsonNode requiredName : required) {
                if (!properties.has(requiredName.asText())) {
                    throw invalidSchema(path + ".required 中的字段必须在 properties 中定义");
                }
            }
        }

        JsonNode additionalProperties = schema.get("additionalProperties");
        if (additionalProperties != null && !additionalProperties.isBoolean()) {
            throw invalidSchema(path + ".additionalProperties 必须是布尔值");
        }

        JsonNode items = schema.get("items");
        if ("array".equals(type.asText())) {
            if (items == null) {
                throw invalidSchema(path + ".items 不能为空");
            }
            validateSchemaNode(items, path + ".items", false);
        }

        validateNumericKeyword(schema, "minLength", path);
        validateNumericKeyword(schema, "maxLength", path);
        validateNumericKeyword(schema, "minItems", path);
        validateNumericKeyword(schema, "maxItems", path);
        validateNumericKeyword(schema, "minimum", path);
        validateNumericKeyword(schema, "maximum", path);
        validateKeywordApplicability(schema, type.asText(), path);
        validateKeywordOrder(schema, "minLength", "maxLength", path);
        validateKeywordOrder(schema, "minItems", "maxItems", path);
        validateKeywordOrder(schema, "minimum", "maximum", path);
    }

    /**
     * 校验一个实际参数节点是否符合 Schema。
     *
     * @param schema 参数 Schema 节点
     * @param value 实际参数节点
     * @param path 参数路径
     * @param errorCode 失败时使用的错误码
     * @throws BusinessException 参数不符合 Schema 时抛出
     */
    private void validateValue(
            JsonNode schema,
            JsonNode value,
            String path,
            ErrorCode errorCode) {
        String type = schema.path("type").asText();
        if (!matchesType(type, value)) {
            throw new BusinessException(errorCode, "工具参数类型不正确: " + path);
        }

        switch (type) {
            case "object" -> validateObject(schema, value, path, errorCode);
            case "array" -> validateArray(schema, value, path, errorCode);
            case "string" -> validateString(schema, value, path, errorCode);
            case "integer", "number" -> validateNumber(schema, value, path, errorCode);
            default -> {
                // 布尔值和 null 不需要额外边界校验。
            }
        }
    }

    /**
     * 校验对象的必填字段、未知字段和嵌套属性。
     *
     * @param schema 对象 Schema
     * @param value 实际对象
     * @param path 参数路径
     * @param errorCode 失败时使用的错误码
     */
    private void validateObject(JsonNode schema, JsonNode value, String path, ErrorCode errorCode) {
        JsonNode required = schema.get("required");
        if (required != null) {
            for (JsonNode requiredName : required) {
                String name = requiredName.asText();
                if (!value.has(name) || value.get(name).isNull()) {
                    throw new BusinessException(errorCode, "缺少工具必填参数: " + name);
                }
            }
        }

        JsonNode properties = schema.path("properties");
        boolean additionalProperties = schema.path("additionalProperties").asBoolean(true);
        Iterator<Map.Entry<String, JsonNode>> fields = value.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            JsonNode propertySchema = properties.get(field.getKey());
            if (propertySchema == null) {
                if (!additionalProperties) {
                    throw new BusinessException(errorCode, "工具参数包含未定义字段: " + field.getKey());
                }
                continue;
            }
            validateValue(propertySchema, field.getValue(), path + "." + field.getKey(), errorCode);
        }
    }

    /**
     * 校验数组长度并递归校验数组元素。
     *
     * @param schema 数组 Schema
     * @param value 实际数组
     * @param path 参数路径
     * @param errorCode 失败时使用的错误码
     */
    private void validateArray(JsonNode schema, JsonNode value, String path, ErrorCode errorCode) {
        validateLength(value.size(), schema, "minItems", "maxItems", path, errorCode);
        JsonNode itemSchema = schema.get("items");
        if (itemSchema != null) {
            for (int index = 0; index < value.size(); index++) {
                validateValue(itemSchema, value.get(index), path + "[" + index + "]", errorCode);
            }
        }
    }

    /**
     * 校验字符串长度边界。
     *
     * @param schema 字符串 Schema
     * @param value 实际字符串
     * @param path 参数路径
     * @param errorCode 失败时使用的错误码
     */
    private void validateString(JsonNode schema, JsonNode value, String path, ErrorCode errorCode) {
        validateLength(value.textValue().length(), schema, "minLength", "maxLength", path, errorCode);
    }

    /**
     * 校验数值范围边界。
     *
     * @param schema 数值 Schema
     * @param value 实际数值
     * @param path 参数路径
     * @param errorCode 失败时使用的错误码
     */
    private void validateNumber(JsonNode schema, JsonNode value, String path, ErrorCode errorCode) {
        double number = value.asDouble();
        if (schema.has("minimum") && number < schema.get("minimum").asDouble()) {
            throw new BusinessException(errorCode, "工具参数小于允许的最小值: " + path);
        }
        if (schema.has("maximum") && number > schema.get("maximum").asDouble()) {
            throw new BusinessException(errorCode, "工具参数大于允许的最大值: " + path);
        }
    }

    /**
     * 校验长度类 Schema 关键字。
     *
     * @param length 实际长度
     * @param schema Schema 节点
     * @param minKeyword 最小长度关键字
     * @param maxKeyword 最大长度关键字
     * @param path 参数路径
     * @param errorCode 失败时使用的错误码
     */
    private void validateLength(
            int length,
            JsonNode schema,
            String minKeyword,
            String maxKeyword,
            String path,
            ErrorCode errorCode) {
        if (schema.has(minKeyword) && length < schema.get(minKeyword).asInt()) {
            throw new BusinessException(errorCode, "工具参数长度小于允许的最小值: " + path);
        }
        if (schema.has(maxKeyword) && length > schema.get(maxKeyword).asInt()) {
            throw new BusinessException(errorCode, "工具参数长度超过允许的最大值: " + path);
        }
    }

    /**
     * 校验 Schema 数值关键字本身是非负整数或合法数字。
     *
     * @param schema Schema 节点
     * @param keyword 数值关键字
     * @param path Schema 路径
     */
    private void validateNumericKeyword(JsonNode schema, String keyword, String path) {
        JsonNode value = schema.get(keyword);
        if (value == null) {
            return;
        }
        boolean valid = (keyword.equals("minimum") || keyword.equals("maximum"))
                ? value.isNumber()
                : value.isIntegralNumber() && value.asInt() >= 0;
        if (!valid) {
            throw invalidSchema(path + "." + keyword + " 类型不正确");
        }
    }

    /**
     * 确认长度和范围关键字只出现在对应的数据类型上。
     *
     * @param schema Schema 节点
     * @param type 当前节点类型
     * @param path Schema 路径
     */
    private void validateKeywordApplicability(JsonNode schema, String type, String path) {
        if ((schema.has("minLength") || schema.has("maxLength")) && !"string".equals(type)) {
            throw invalidSchema(path + " 只有 string 类型才能使用字符串长度约束");
        }
        if ((schema.has("minItems") || schema.has("maxItems") || schema.has("items"))
                && !"array".equals(type)) {
            throw invalidSchema(path + " 只有 array 类型才能使用数组约束");
        }
        if ((schema.has("minimum") || schema.has("maximum"))
                && !"integer".equals(type)
                && !"number".equals(type)) {
            throw invalidSchema(path + " 只有 number 或 integer 类型才能使用数值范围约束");
        }
        if ((schema.has("properties") || schema.has("required") || schema.has("additionalProperties"))
                && !"object".equals(type)) {
            throw invalidSchema(path + " 只有 object 类型才能使用对象约束");
        }
    }

    /**
     * 确认最小值不大于最大值。
     *
     * @param schema Schema 节点
     * @param minimumKeyword 最小值关键字
     * @param maximumKeyword 最大值关键字
     * @param path Schema 路径
     */
    private void validateKeywordOrder(
            JsonNode schema,
            String minimumKeyword,
            String maximumKeyword,
            String path) {
        if (schema.has(minimumKeyword)
                && schema.has(maximumKeyword)
                && schema.get(minimumKeyword).asDouble() > schema.get(maximumKeyword).asDouble()) {
            throw invalidSchema(path + " 的最小约束不能大于最大约束");
        }
    }

    /**
     * 判断 JSON 节点是否符合 Schema 类型。
     *
     * @param type Schema 类型
     * @param value 实际 JSON 节点
     * @return 类型匹配时返回 {@code true}
     */
    private boolean matchesType(String type, JsonNode value) {
        return switch (type) {
            case "object" -> value != null && value.isObject();
            case "array" -> value != null && value.isArray();
            case "string" -> value != null && value.isTextual();
            case "integer" -> value != null && value.isIntegralNumber();
            case "number" -> value != null && value.isNumber();
            case "boolean" -> value != null && value.isBoolean();
            case "null" -> value == null || value.isNull();
            default -> false;
        };
    }

    /**
     * 判断 Schema 类型是否在安全子集内。
     *
     * @param type Schema 类型名称
     * @return 支持时返回 {@code true}
     */
    private boolean supportedType(String type) {
        return switch (type) {
            case "object", "array", "string", "integer", "number", "boolean", "null" -> true;
            default -> false;
        };
    }

    /**
     * 创建统一的 Schema 错误。
     *
     * @param message 安全的校验失败说明
     * @return 工具 Schema 业务异常
     */
    private BusinessException invalidSchema(String message) {
        return new BusinessException(ErrorCode.TOOL_SCHEMA_INVALID, message);
    }
}
