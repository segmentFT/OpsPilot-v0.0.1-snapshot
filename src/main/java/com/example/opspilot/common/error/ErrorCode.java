package com.example.opspilot.common.error;

import org.springframework.http.HttpStatus;

/**
 * 系统基础错误码。
 *
 * <p>错误码面向 API 客户端保持稳定，具体异常信息只记录在服务端日志中，避免把内部实现细节泄露给调用方。</p>
 */
public enum ErrorCode {
    /** 请求参数不符合接口约束。 */
    INVALID_REQUEST("INVALID_REQUEST", "请求参数不合法", HttpStatus.BAD_REQUEST),
    /** 服务端发生未分类异常。 */
    INTERNAL_ERROR("INTERNAL_ERROR", "服务暂时不可用", HttpStatus.INTERNAL_SERVER_ERROR),
    /** 当前请求没有对应的资源。 */
    NOT_FOUND("NOT_FOUND", "资源不存在", HttpStatus.NOT_FOUND),
    /** 用户名或密码错误，响应不区分具体失败原因。 */
    AUTHENTICATION_FAILED("AUTHENTICATION_FAILED", "用户名或密码错误", HttpStatus.UNAUTHORIZED),
    /** 请求没有携带有效身份凭据。 */
    UNAUTHORIZED("UNAUTHORIZED", "请先登录", HttpStatus.UNAUTHORIZED),
    /** 当前用户已经登录，但不具备执行目标操作的权限。 */
    ACCESS_DENIED("ACCESS_DENIED", "没有执行该操作的权限", HttpStatus.FORBIDDEN),
    /** 新建用户使用了系统中已经存在的用户名。 */
    USER_ALREADY_EXISTS("USER_ALREADY_EXISTS", "用户名已存在", HttpStatus.CONFLICT),
    /** 目标用户不存在。 */
    USER_NOT_FOUND("USER_NOT_FOUND", "用户不存在", HttpStatus.NOT_FOUND),
    /** 目标项目不存在。 */
    PROJECT_NOT_FOUND("PROJECT_NOT_FOUND", "项目不存在", HttpStatus.NOT_FOUND),
    /** 目标服务不存在，或不属于当前项目。 */
    SERVICE_NOT_FOUND("SERVICE_NOT_FOUND", "服务不存在或不属于当前项目", HttpStatus.NOT_FOUND),
    /** 知识库文档不存在。 */
    KNOWLEDGE_DOCUMENT_NOT_FOUND("KNOWLEDGE_DOCUMENT_NOT_FOUND", "知识库文档不存在", HttpStatus.NOT_FOUND),
    /** 上传文件为空或没有可处理内容。 */
    KNOWLEDGE_DOCUMENT_EMPTY("KNOWLEDGE_DOCUMENT_EMPTY", "上传文件为空或没有可处理文本", HttpStatus.BAD_REQUEST),
    /** 上传文件超过知识库配置的大小限制。 */
    KNOWLEDGE_FILE_TOO_LARGE("KNOWLEDGE_FILE_TOO_LARGE", "上传文件超过大小限制", HttpStatus.PAYLOAD_TOO_LARGE),
    /** 上传文件不是系统允许的 Markdown 或 PDF 格式。 */
    KNOWLEDGE_FORMAT_UNSUPPORTED("KNOWLEDGE_FORMAT_UNSUPPORTED", "仅支持 Markdown 和 PDF 文件", HttpStatus.UNSUPPORTED_MEDIA_TYPE),
    /** 原始文件无法安全写入或读取。 */
    KNOWLEDGE_STORAGE_FAILED("KNOWLEDGE_STORAGE_FAILED", "知识库文件存储失败", HttpStatus.INTERNAL_SERVER_ERROR),
    /** 目标文档当前状态不允许执行请求的操作。 */
    KNOWLEDGE_DOCUMENT_STATE_CONFLICT("KNOWLEDGE_DOCUMENT_STATE_CONFLICT", "文档当前状态不允许执行该操作", HttpStatus.CONFLICT),
    /** 异步导入任务暂时无法分发。 */
    KNOWLEDGE_IMPORT_UNAVAILABLE("KNOWLEDGE_IMPORT_UNAVAILABLE", "知识库导入服务暂时不可用", HttpStatus.SERVICE_UNAVAILABLE),
    /** 知识库检索依赖的向量服务或数据库暂时不可用。 */
    KNOWLEDGE_SEARCH_UNAVAILABLE("KNOWLEDGE_SEARCH_UNAVAILABLE", "知识库检索服务暂时不可用", HttpStatus.SERVICE_UNAVAILABLE),
    /** Agent 使用的模型服务暂时不可用，且当前配置未启用本地兜底。 */
    AGENT_MODEL_UNAVAILABLE("AGENT_MODEL_UNAVAILABLE", "Agent 模型服务暂时不可用", HttpStatus.SERVICE_UNAVAILABLE),
    /** Agent 模型返回了无法安全处理的空响应。 */
    AGENT_RESPONSE_INVALID("AGENT_RESPONSE_INVALID", "Agent 未生成有效回答", HttpStatus.BAD_GATEWAY),
    /** 当前部署关闭了评测能力，不能执行评测运行。 */
    AGENT_EVALUATION_DISABLED(
            "AGENT_EVALUATION_DISABLED",
            "Agent 评测能力当前未启用",
            HttpStatus.SERVICE_UNAVAILABLE),
    /** 评测请求筛选后没有可运行的题目。 */
    AGENT_EVALUATION_EMPTY(
            "AGENT_EVALUATION_EMPTY",
            "没有符合条件的 Agent 评测题目",
            HttpStatus.BAD_REQUEST),
    /** 指定的评测运行不存在，或不属于当前项目。 */
    AGENT_EVALUATION_RUN_NOT_FOUND(
            "AGENT_EVALUATION_RUN_NOT_FOUND",
            "Agent 评测运行不存在",
            HttpStatus.NOT_FOUND),
    /** 会话不存在，或当前用户没有访问该会话的权限。 */
    CONVERSATION_NOT_FOUND("CONVERSATION_NOT_FOUND", "会话不存在", HttpStatus.NOT_FOUND),
    /** 请求引用的工具定义不存在。 */
    TOOL_NOT_FOUND("TOOL_NOT_FOUND", "工具不存在", HttpStatus.NOT_FOUND),
    /** 工具定义当前被停用，不能被 Agent 发现或调用。 */
    TOOL_DISABLED("TOOL_DISABLED", "工具当前已停用", HttpStatus.CONFLICT),
    /** 工具名称、权限、风险或超时等注册元数据不符合安全约束。 */
    TOOL_DEFINITION_INVALID("TOOL_DEFINITION_INVALID", "工具定义不合法", HttpStatus.BAD_REQUEST),
    /** 工具输入参数 JSON Schema 不符合注册中心支持的安全子集。 */
    TOOL_SCHEMA_INVALID("TOOL_SCHEMA_INVALID", "工具参数 Schema 不合法", HttpStatus.BAD_REQUEST),
    /** Agent 提交的工具参数没有通过注册定义的校验。 */
    TOOL_INVOCATION_INVALID("TOOL_INVOCATION_INVALID", "工具参数不符合定义", HttpStatus.BAD_REQUEST),
    /** 审批任务不存在，或不属于当前项目。 */
    APPROVAL_TASK_NOT_FOUND("APPROVAL_TASK_NOT_FOUND", "审批任务不存在", HttpStatus.NOT_FOUND),
    /** 请求使用了只读工具，不需要进入高风险操作审批流程。 */
    APPROVAL_NOT_REQUIRED("APPROVAL_NOT_REQUIRED", "该工具不需要审批", HttpStatus.BAD_REQUEST),
    /** 同一个幂等键已经绑定了不同的工具参数。 */
    APPROVAL_IDEMPOTENCY_CONFLICT(
            "APPROVAL_IDEMPOTENCY_CONFLICT",
            "幂等键已经用于其他审批请求",
            HttpStatus.CONFLICT),
    /** 审批任务当前状态不允许执行目标操作。 */
    APPROVAL_STATE_CONFLICT("APPROVAL_STATE_CONFLICT", "审批任务当前状态不允许该操作", HttpStatus.CONFLICT),
    /** 审批任务已超过允许决策或执行的时间。 */
    APPROVAL_EXPIRED("APPROVAL_EXPIRED", "审批任务已过期", HttpStatus.CONFLICT),
    /** 配置禁止审批人批准自己发起的高风险操作。 */
    APPROVAL_SELF_DECISION_FORBIDDEN(
            "APPROVAL_SELF_DECISION_FORBIDDEN",
            "不能审批自己发起的高风险操作",
            HttpStatus.FORBIDDEN),
    /** 审批任务正在被其他执行节点处理。 */
    APPROVAL_EXECUTION_IN_PROGRESS(
            "APPROVAL_EXECUTION_IN_PROGRESS",
            "审批任务正在执行，请勿重复提交",
            HttpStatus.CONFLICT),
    /** 当前部署没有提供目标工具的获批执行器。 */
    APPROVAL_EXECUTOR_NOT_FOUND(
            "APPROVAL_EXECUTOR_NOT_FOUND",
            "目标工具暂时没有可用执行器",
            HttpStatus.SERVICE_UNAVAILABLE),
    /** Redis 锁服务暂时不可用，不能安全执行写操作。 */
    APPROVAL_LOCK_UNAVAILABLE(
            "APPROVAL_LOCK_UNAVAILABLE",
            "审批执行锁服务暂时不可用",
            HttpStatus.SERVICE_UNAVAILABLE),
    /** 获批工具执行失败，任务保留为可重试状态。 */
    APPROVAL_EXECUTION_FAILED(
            "APPROVAL_EXECUTION_FAILED",
            "获批工具执行失败",
            HttpStatus.BAD_GATEWAY),
    /** 审批参数或工具安全契约在审批后发生变化。 */
    APPROVAL_REQUEST_CHANGED(
            "APPROVAL_REQUEST_CHANGED",
            "审批参数或工具定义已发生变化，请重新发起审批",
            HttpStatus.CONFLICT);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    /**
     * 创建错误码定义。
     *
     * @param code 对外稳定错误码
     * @param message 默认安全提示语
     * @param httpStatus 与错误语义对应的 HTTP 状态码
     */
    ErrorCode(String code, String message, HttpStatus httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    /**
     * 获取对外错误码。
     *
     * @return 错误码字符串
     */
    public String code() {
        return code;
    }

    /**
     * 获取默认安全提示语。
     *
     * @return 默认提示语
     */
    public String message() {
        return message;
    }

    /**
     * 获取该错误应返回的 HTTP 状态码。
     *
     * <p>全局异常处理器使用该状态码保持 HTTP 协议语义与业务错误码一致，
     * 例如资源不存在返回 404，而不是统一返回 400。</p>
     *
     * @return 与错误语义对应的 HTTP 状态码
     */
    public HttpStatus httpStatus() {
        return httpStatus;
    }
}
