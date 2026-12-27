package com.example.opspilot.auth.domain;

/**
 * 用户账号状态。
 *
 * <p>被禁用的用户不能通过用户名和密码获取新的访问令牌。已经签发的令牌有效期较短，
 * 并会在到期后失效；项目权限仍在每次授权时从数据库实时读取。</p>
 */
public enum UserStatus {
    /** 账号可正常登录和访问已授权资源。 */
    ACTIVE,
    /** 账号已被管理员禁用，不能获取新的访问令牌。 */
    DISABLED
}
