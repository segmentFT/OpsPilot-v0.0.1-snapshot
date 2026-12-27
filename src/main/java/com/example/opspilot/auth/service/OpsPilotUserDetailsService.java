package com.example.opspilot.auth.service;

import com.example.opspilot.auth.domain.UserAccount;
import com.example.opspilot.auth.domain.UserStatus;
import com.example.opspilot.auth.repository.UserAccountRepository;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * 将 OpsPilot 用户账号转换为 Spring Security 用户详情。
 *
 * <p>用户名不存在时抛出标准异常，外层登录服务会统一返回“用户名或密码错误”，
 * 从而避免通过错误差异枚举已注册用户名。</p>
 */
@Service
public class OpsPilotUserDetailsService implements UserDetailsService {

    private final UserAccountRepository userAccountRepository;

    /**
     * 创建用户详情服务。
     *
     * @param userAccountRepository 用户账号仓储
     */
    public OpsPilotUserDetailsService(UserAccountRepository userAccountRepository) {
        this.userAccountRepository = userAccountRepository;
    }

    /**
     * 按用户名加载密码哈希、账号状态和系统角色。
     *
     * @param username 登录用户名
     * @return Spring Security 用户详情
     * @throws UsernameNotFoundException 用户不存在时抛出
     */
    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        UserAccount account = userAccountRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("用户不存在"));
        String[] authorities = account.systemRoles().stream()
                .map(role -> "ROLE_" + role.name())
                .toArray(String[]::new);
        return User.withUsername(account.username())
                .password(account.passwordHash())
                .authorities(authorities)
                .disabled(account.status() == UserStatus.DISABLED)
                .build();
    }
}
