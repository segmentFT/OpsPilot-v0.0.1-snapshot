package com.example.opspilot.approval.service;

import com.example.opspilot.tool.domain.ToolDefinition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;

/**
 * 审批参数和工具安全契约指纹计算器。
 *
 * <p>对象字段在摘要前按名称排序，使相同 JSON 参数不受客户端字段顺序影响。执行阶段重新计算摘要，
 * 可以发现数据库参数被修改或工具的权限、风险、Schema 等安全契约在审批后发生变化。</p>
 */
@Component
public class ApprovalFingerprintService {

    private final ObjectMapper objectMapper;

    /**
     * 创建审批指纹计算器。
     *
     * @param objectMapper JSON 映射器
     */
    public ApprovalFingerprintService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 计算工具名称和实际参数的稳定摘要。
     *
     * @param toolName 工具稳定名称
     * @param arguments 工具参数 JSON
     * @return 小写十六进制 SHA-256 摘要
     */
    public String requestHash(String toolName, JsonNode arguments) {
        ObjectNode value = objectMapper.createObjectNode();
        value.put("toolName", toolName);
        value.set("arguments", canonicalize(arguments));
        return sha256(value.toString());
    }

    /**
     * 计算影响工具安全执行的注册契约摘要。
     *
     * @param definition 工具注册定义
     * @return 小写十六进制 SHA-256 摘要
     */
    public String toolContractHash(ToolDefinition definition) {
        ObjectNode value = objectMapper.createObjectNode();
        value.put("id", definition.id().toString());
        value.put("name", definition.name());
        value.set("inputSchema", parseSchema(definition.inputSchema()));
        value.put("operationType", definition.operationType().name());
        value.put("requiredPermission", definition.requiredPermission().name());
        value.put("riskLevel", definition.riskLevel().name());
        value.put("timeoutMillis", definition.timeoutMillis());
        value.put("enabled", definition.enabled());
        return sha256(canonicalize(value).toString());
    }

    /**
     * 解析已经由工具注册中心校验过的 JSON Schema。
     *
     * @param schemaText JSON Schema 文本
     * @return Schema JSON 节点
     * @throws IllegalStateException 数据库中的工具 Schema 损坏时抛出
     */
    private JsonNode parseSchema(String schemaText) {
        try {
            return objectMapper.readTree(schemaText);
        } catch (Exception exception) {
            throw new IllegalStateException("已注册工具的参数 Schema 无法解析", exception);
        }
    }

    /**
     * 递归生成字段顺序稳定的 JSON 节点。
     *
     * @param value 原始 JSON 节点
     * @return 对象字段已排序、数组顺序保持不变的新节点
     */
    private JsonNode canonicalize(JsonNode value) {
        if (value == null || value.isNull() || value.isValueNode()) {
            return value;
        }
        if (value.isArray()) {
            ArrayNode array = objectMapper.createArrayNode();
            value.forEach(item -> array.add(canonicalize(item)));
            return array;
        }
        ObjectNode object = objectMapper.createObjectNode();
        value.properties().stream()
                .sorted(Comparator.comparing(java.util.Map.Entry::getKey))
                .forEach(entry -> object.set(entry.getKey(), canonicalize(entry.getValue())));
        return object;
    }

    /**
     * 计算文本的 SHA-256 摘要。
     *
     * @param value 待摘要文本
     * @return 小写十六进制摘要
     * @throws IllegalStateException 当前 Java 运行环境不支持 SHA-256 时抛出
     */
    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("当前运行环境不支持 SHA-256", exception);
        }
    }
}
