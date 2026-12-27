package com.example.opspilot.auth.domain;

/**
 * OpsPilot 支持的角色代码。
 *
 * <p>{@link #ADMIN} 可以作为系统角色或项目角色使用；系统管理员能够管理用户并访问全部项目。
 * {@link #DEVELOPER} 与 {@link #VIEWER} 只作为项目角色使用，用于限制具体项目内的操作范围。</p>
 */
public enum RoleCode {
    /** 管理员，可以管理成员、调用工具并审批高风险操作。 */
    ADMIN,
    /** 开发者，可以读取项目数据、执行只读工具并申请高风险工具操作。 */
    DEVELOPER,
    /** 访客，只能查看被授权项目中的非敏感数据。 */
    VIEWER
}
