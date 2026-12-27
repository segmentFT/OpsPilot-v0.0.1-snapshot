package com.example.opspilot.auth.repository;

import com.example.opspilot.auth.domain.RoleCode;
import com.example.opspilot.auth.domain.UserAccount;
import com.example.opspilot.auth.domain.UserStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 基于 Spring JDBC 的用户账号仓储实现。
 *
 * <p>用户主表和系统角色表分开读取，确保账号即使没有系统角色也可以正常登录。
 * 查询结果中的密码哈希只提供给 Spring Security，不会写入日志或接口响应。</p>
 */
@Repository
public class JdbcUserAccountRepository implements UserAccountRepository {

    private final JdbcTemplate jdbcTemplate;

    /**
     * 创建 JDBC 用户账号仓储。
     *
     * @param jdbcTemplate Spring JDBC 操作入口
     */
    public JdbcUserAccountRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 按用户名查询账号，并补充查询该账号拥有的系统角色。
     *
     * @param username 登录用户名
     * @return 用户账号；不存在时返回空
     */
    @Override
    public Optional<UserAccount> findByUsername(String username) {
        return jdbcTemplate.query(
                        "SELECT id, username, password_hash, status FROM sys_user WHERE username = ?",
                        this::mapUserWithoutRoles,
                        username)
                .stream()
                .findFirst()
                .map(this::withSystemRoles);
    }

    /**
     * 按用户唯一标识查询账号，并补充查询该账号拥有的系统角色。
     *
     * @param userId 用户唯一标识
     * @return 用户账号；不存在时返回空
     */
    @Override
    public Optional<UserAccount> findById(UUID userId) {
        return jdbcTemplate.query(
                        "SELECT id, username, password_hash, status FROM sys_user WHERE id = ?",
                        this::mapUserWithoutRoles,
                        userId)
                .stream()
                .findFirst()
                .map(this::withSystemRoles);
    }

    /**
     * 插入用户主记录，密码字段只接受认证服务生成的哈希值。
     *
     * @param userId 新用户唯一标识
     * @param username 登录用户名
     * @param passwordHash BCrypt 密码哈希
     * @param status 初始账号状态
     */
    @Override
    public void create(UUID userId, String username, String passwordHash, UserStatus status) {
        jdbcTemplate.update(
                "INSERT INTO sys_user (id, username, password_hash, status) VALUES (?, ?, ?, ?)",
                userId,
                username,
                passwordHash,
                status.name());
    }

    /**
     * 写入用户的系统角色关系，重复授权不会生成重复记录。
     *
     * @param userId 用户唯一标识
     * @param roleCode 系统角色
     */
    @Override
    public void addSystemRole(UUID userId, RoleCode roleCode) {
        jdbcTemplate.update(
                "INSERT INTO user_system_role (user_id, role_code) VALUES (?, ?) ON CONFLICT DO NOTHING",
                userId,
                roleCode.name());
    }

    /**
     * 通过轻量存在性查询判断数据库是否已有用户。
     *
     * @return 至少存在一个用户时返回 {@code true}
     */
    @Override
    public boolean existsAnyUser() {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sys_user", Integer.class);
        return count != null && count > 0;
    }

    /**
     * 将用户结果集转换为暂不包含系统角色的账号对象。
     *
     * @param resultSet JDBC 查询结果集
     * @param rowNumber 当前行号
     * @return 用户账号基础信息
     * @throws SQLException 读取结果集失败时抛出
     */
    private UserAccount mapUserWithoutRoles(ResultSet resultSet, int rowNumber) throws SQLException {
        return new UserAccount(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("username"),
                resultSet.getString("password_hash"),
                UserStatus.valueOf(resultSet.getString("status")),
                Set.of());
    }

    /**
     * 查询并附加用户的系统角色。
     *
     * @param userAccount 不含系统角色的账号信息
     * @return 包含完整系统角色集合的账号信息
     */
    private UserAccount withSystemRoles(UserAccount userAccount) {
        EnumSet<RoleCode> roles = EnumSet.noneOf(RoleCode.class);
        jdbcTemplate.queryForList(
                        "SELECT role_code FROM user_system_role WHERE user_id = ?",
                        String.class,
                        userAccount.id())
                .stream()
                .map(RoleCode::valueOf)
                .forEach(roles::add);
        return new UserAccount(
                userAccount.id(),
                userAccount.username(),
                userAccount.passwordHash(),
                userAccount.status(),
                Set.copyOf(roles));
    }
}
