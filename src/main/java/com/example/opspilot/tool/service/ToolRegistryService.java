package com.example.opspilot.tool.service;

import com.example.opspilot.auth.domain.PermissionCode;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.tool.ToolOperationType;
import com.example.opspilot.tool.domain.ToolDefinition;
import com.example.opspilot.tool.domain.ToolRiskLevel;
import com.example.opspilot.tool.repository.ToolDefinitionRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 工具注册中心应用服务。
 *
 * <p>该服务是工具元数据的唯一业务入口，负责名称规范化、权限与风险一致性校验、JSON Schema
 * 校验、启用状态查询以及调用参数校验。它不直接执行外部系统操作，实际执行仍由后续工具适配器负责。</p>
 */
@Service
public class ToolRegistryService {

    private static final Pattern TOOL_NAME_PATTERN = Pattern.compile("[a-z][a-z0-9._-]{2,99}");
    private static final long MIN_TIMEOUT_MILLIS = 100L;
    private static final long MAX_TIMEOUT_MILLIS = 120_000L;

    private final ToolDefinitionRepository repository;
    private final ToolParameterSchemaValidator schemaValidator;

    /**
     * 创建工具注册中心服务。
     *
     * @param repository 工具定义仓储
     * @param schemaValidator 工具参数 Schema 校验器
     */
    public ToolRegistryService(
            ToolDefinitionRepository repository,
            ToolParameterSchemaValidator schemaValidator) {
        this.repository = repository;
        this.schemaValidator = schemaValidator;
    }

    /**
     * 注册或更新一个工具定义。
     *
     * <p>工具名称是幂等键。更新已有工具时沿用原有唯一标识和创建时间，避免审计或调用记录
     * 因为管理员修改描述而断裂。注册成功后返回数据库中的最终定义。</p>
     *
     * @param candidate 待注册的工具定义
     * @return 已保存的工具定义
     * @throws BusinessException 元数据不合法或数据库保存失败时抛出
     */
    @Transactional
    public ToolDefinition register(ToolDefinition candidate) {
        ToolDefinition normalized = normalizeAndValidate(candidate);
        ToolDefinition existing = repository.findByName(normalized.name()).orElse(null);
        Instant now = Instant.now();
        ToolDefinition persisted = new ToolDefinition(
                existing == null ? normalized.id() : existing.id(),
                normalized.name(),
                normalized.displayName(),
                normalized.description(),
                normalized.inputSchema(),
                normalized.operationType(),
                normalized.requiredPermission(),
                normalized.riskLevel(),
                normalized.timeoutMillis(),
                normalized.enabled(),
                existing == null ? normalized.createdAt() : existing.createdAt(),
                now);
        try {
            repository.save(persisted);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(ErrorCode.TOOL_DEFINITION_INVALID, "工具名称已经被注册");
        } catch (DataAccessException exception) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR);
        }
        return repository.findByName(persisted.name()).orElse(persisted);
    }

    /**
     * 查询全部工具定义。
     *
     * @return 工具定义列表
     */
    public List<ToolDefinition> listAll() {
        return List.copyOf(repository.findAll());
    }

    /**
     * 查询当前启用的工具定义，供 Agent 构造工具目录或模型工具描述使用。
     *
     * @return 启用工具列表
     */
    public List<ToolDefinition> listEnabled() {
        return List.copyOf(repository.findEnabled());
    }

    /**
     * 按名称查询工具定义。
     *
     * @param name 工具稳定名称
     * @return 工具定义
     * @throws BusinessException 工具不存在时抛出
     */
    public ToolDefinition get(String name) {
        String normalizedName = normalizeName(name);
        return repository.findByName(normalizedName)
                .orElseThrow(() -> new BusinessException(ErrorCode.TOOL_NOT_FOUND));
    }

    /**
     * 查询一个可被调用的工具，并校验实际参数。
     *
     * @param name 工具稳定名称
     * @param arguments Agent 传入的工具参数
     * @return 已启用的工具定义
     * @throws BusinessException 工具不存在、已停用或参数不合法时抛出
     */
    public ToolDefinition validateInvocation(String name, Map<String, Object> arguments) {
        ToolDefinition definition = get(name);
        if (!definition.enabled()) {
            throw new BusinessException(ErrorCode.TOOL_DISABLED);
        }
        schemaValidator.validateArguments(definition.inputSchema(), arguments);
        return definition;
    }

    /**
     * 规范化并校验工具定义的业务约束。
     *
     * @param candidate 待校验的工具定义
     * @return 名称、描述和 Schema 已规范化的工具定义
     * @throws BusinessException 任一注册约束不满足时抛出
     */
    private ToolDefinition normalizeAndValidate(ToolDefinition candidate) {
        if (candidate == null) {
            throw new BusinessException(ErrorCode.TOOL_DEFINITION_INVALID, "工具定义不能为空");
        }
        String name = normalizeName(candidate.name());
        String displayName = requireText(candidate.displayName(), "工具中文名称不能为空", 150);
        String description = requireText(candidate.description(), "工具描述不能为空", 1000);
        if (candidate.operationType() == null
                || candidate.requiredPermission() == null
                || candidate.riskLevel() == null) {
            throw new BusinessException(ErrorCode.TOOL_DEFINITION_INVALID, "工具操作类型、权限和风险等级不能为空");
        }
        PermissionCode expectedPermission = candidate.operationType() == ToolOperationType.READ_ONLY
                ? PermissionCode.TOOL_READ_EXECUTE
                : PermissionCode.TOOL_WRITE_REQUEST;
        if (candidate.requiredPermission() != expectedPermission) {
            throw new BusinessException(
                    ErrorCode.TOOL_DEFINITION_INVALID,
                    "工具操作类型与所需权限不匹配");
        }
        if (candidate.operationType() == ToolOperationType.WRITE_REQUIRES_APPROVAL
                && candidate.riskLevel() != ToolRiskLevel.HIGH
                && candidate.riskLevel() != ToolRiskLevel.CRITICAL) {
            throw new BusinessException(
                    ErrorCode.TOOL_DEFINITION_INVALID,
                    "需要审批的写工具风险等级必须为 HIGH 或 CRITICAL");
        }
        if (candidate.timeoutMillis() < MIN_TIMEOUT_MILLIS
                || candidate.timeoutMillis() > MAX_TIMEOUT_MILLIS) {
            throw new BusinessException(
                    ErrorCode.TOOL_DEFINITION_INVALID,
                    "工具超时时间必须位于 100 到 120000 毫秒之间");
        }
        String inputSchema = schemaValidator.normalizeAndValidateSchema(candidate.inputSchema());
        Instant now = Instant.now();
        return new ToolDefinition(
                candidate.id() == null ? UUID.randomUUID() : candidate.id(),
                name,
                displayName,
                description,
                inputSchema,
                candidate.operationType(),
                candidate.requiredPermission(),
                candidate.riskLevel(),
                candidate.timeoutMillis(),
                candidate.enabled(),
                candidate.createdAt() == null ? now : candidate.createdAt(),
                now);
    }

    /**
     * 校验并规范化工具名称。
     *
     * @param name 原始工具名称
     * @return 小写、去除首尾空白后的工具名称
     * @throws BusinessException 名称为空或不符合稳定标识规则时抛出
     */
    private String normalizeName(String name) {
        String normalized = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        if (!TOOL_NAME_PATTERN.matcher(normalized).matches()) {
            throw new BusinessException(
                    ErrorCode.TOOL_DEFINITION_INVALID,
                    "工具名称必须以小写字母开头，并只包含小写字母、数字、点、下划线和短横线");
        }
        return normalized;
    }

    /**
     * 校验并规范化文本型工具元数据。
     *
     * @param value 待校验文本
     * @param emptyMessage 为空时的提示
     * @param maxLength 最大字符数
     * @return 去除首尾空白后的文本
     * @throws BusinessException 文本为空或超长时抛出
     */
    private String requireText(String value, String emptyMessage, int maxLength) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty()) {
            throw new BusinessException(ErrorCode.TOOL_DEFINITION_INVALID, emptyMessage);
        }
        if (normalized.length() > maxLength) {
            throw new BusinessException(ErrorCode.TOOL_DEFINITION_INVALID, "工具描述超过长度限制");
        }
        return normalized;
    }
}
