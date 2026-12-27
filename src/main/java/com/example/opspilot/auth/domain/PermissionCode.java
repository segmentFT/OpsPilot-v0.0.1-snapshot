package com.example.opspilot.auth.domain;

/**
 * 可以在项目范围内授予的细粒度权限。
 *
 * <p>业务代码只依赖这些稳定权限，不直接判断角色名称。角色到权限的映射集中在授权策略中，
 * 从而避免工具模块和审批模块各自维护一套容易产生偏差的权限规则。</p>
 */
public enum PermissionCode {
    /** 查看项目及其关联业务数据。 */
    PROJECT_READ,
    /** 修改项目成员及其项目角色。 */
    PROJECT_MEMBER_MANAGE,
    /** 上传知识文档、重试失败的导入任务以及维护知识库内容。 */
    KNOWLEDGE_WRITE,
    /** 执行不会改变外部系统状态的只读工具。 */
    TOOL_READ_EXECUTE,
    /** 为会改变外部系统状态的工具创建待审批请求。 */
    TOOL_WRITE_REQUEST,
    /** 审批或拒绝项目内的高风险操作。 */
    APPROVAL_DECIDE
}
