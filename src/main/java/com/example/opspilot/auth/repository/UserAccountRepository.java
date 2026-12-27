package com.example.opspilot.auth.repository;

import com.example.opspilot.auth.domain.RoleCode;
import com.example.opspilot.auth.domain.UserAccount;
import com.example.opspilot.auth.domain.UserStatus;

import java.util.Optional;
import java.util.UUID;

/**
 * 用户账号持久化接口。
 *
 * <p>接口位于认证模块内部，用于隔离 JDBC 细节。密码参数必须是已经编码的哈希值，
 * 调用方不能把明文密码交给仓储保存。</p>
 */
public interface UserAccountRepository {

    /**
     * 按用户名查询账号及其系统角色。
     *
     * @param username 登录用户名
     * @return 找到的账号；用户名不存在时返回空
     */
    Optional<UserAccount> findByUsername(String username);

    /**
     * 按唯一标识查询账号及其系统角色。
     *
     * @param userId 用户唯一标识
     * @return 找到的账号；用户不存在时返回空
     */
    Optional<UserAccount> findById(UUID userId);

    /**
     * 保存一个新用户账号。
     *
     * @param userId 新用户唯一标识
     * @param username 登录用户名
     * @param passwordHash BCrypt 密码哈希
     * @param status 初始账号状态
     */
    void create(UUID userId, String username, String passwordHash, UserStatus status);

    /**
     * 为用户添加系统级角色。
     *
     * @param userId 用户唯一标识
     * @param roleCode 系统角色；当前只允许管理员
     */
    void addSystemRole(UUID userId, RoleCode roleCode);

    /**
     * 判断系统中是否已经存在任意用户。
     *
     * @return 存在用户时返回 {@code true}
     */
    boolean existsAnyUser();
}
