package com.example.opspilot.project.web;

import com.example.opspilot.auth.domain.RoleCode;
import jakarta.validation.constraints.NotNull;

/**
 * 新增或替换项目成员角色的请求。
 *
 * @param roleCode 要授予的项目角色，每名用户在同一项目中只能有一个角色
 */
public record AssignProjectRoleRequest(@NotNull(message = "项目角色不能为空") RoleCode roleCode) {
}
