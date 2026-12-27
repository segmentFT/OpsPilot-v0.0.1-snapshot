package com.example.opspilot.auth.repository;

import com.example.opspilot.auth.domain.RoleCode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 基于 Spring JDBC 的项目成员角色仓储实现。
 *
 * <p>数据库唯一约束保证每名用户在一个项目中只有一个角色。授权写入使用 PostgreSQL 冲突更新，
 * 使重复分配操作具备幂等性。</p>
 */
@Repository
public class JdbcProjectPermissionRepository implements ProjectPermissionRepository {

    private final JdbcTemplate jdbcTemplate;

    /**
     * 创建项目权限仓储。
     *
     * @param jdbcTemplate Spring JDBC 操作入口
     */
    public JdbcProjectPermissionRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 查询用户在指定项目中的角色集合。
     *
     * @param userId 用户唯一标识
     * @param projectId 项目唯一标识
     * @return 不可修改的角色集合
     */
    @Override
    public Set<RoleCode> findRoles(UUID userId, UUID projectId) {
        return jdbcTemplate.queryForList(
                        "SELECT role_code FROM user_project_permission WHERE user_id = ? AND project_id = ?",
                        String.class,
                        userId,
                        projectId)
                .stream()
                .map(RoleCode::valueOf)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * 新增或替换项目成员角色。
     *
     * @param userId 用户唯一标识
     * @param projectId 项目唯一标识
     * @param roleCode 新项目角色
     */
    @Override
    public void assignRole(UUID userId, UUID projectId, RoleCode roleCode) {
        jdbcTemplate.update(
                """
                INSERT INTO user_project_permission (user_id, project_id, role_code)
                VALUES (?, ?, ?)
                ON CONFLICT (user_id, project_id)
                DO UPDATE SET role_code = EXCLUDED.role_code, created_at = CURRENT_TIMESTAMP
                """,
                userId,
                projectId,
                roleCode.name());
    }

    /**
     * 删除项目成员关系；关系不存在时保持幂等成功。
     *
     * @param userId 用户唯一标识
     * @param projectId 项目唯一标识
     */
    @Override
    public void removeRole(UUID userId, UUID projectId) {
        jdbcTemplate.update(
                "DELETE FROM user_project_permission WHERE user_id = ? AND project_id = ?",
                userId,
                projectId);
    }

    /**
     * 判断项目表中是否存在目标记录。
     *
     * @param projectId 项目唯一标识
     * @return 项目存在时返回 {@code true}
     */
    @Override
    public boolean projectExists(UUID projectId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM project WHERE id = ?",
                Integer.class,
                projectId);
        return count != null && count > 0;
    }
}
