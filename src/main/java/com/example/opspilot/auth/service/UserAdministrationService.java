package com.example.opspilot.auth.service;

import com.example.opspilot.auth.domain.RoleCode;
import com.example.opspilot.auth.domain.UserAccount;
import com.example.opspilot.auth.domain.UserStatus;
import com.example.opspilot.auth.repository.UserAccountRepository;
import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * 管理用户账号创建和系统管理员授权。
 *
 * <p>该服务不暴露密码哈希。调用入口必须由方法级安全规则限制为系统管理员，
 * 首次空数据库引导是唯一不依赖已有管理员的调用场景。</p>
 */
@Service
public class UserAdministrationService {

    private final UserAccountRepository userAccountRepository;
    private final PasswordEncoder passwordEncoder;

    /**
     * 创建用户管理服务。
     *
     * @param userAccountRepository 用户账号仓储
     * @param passwordEncoder BCrypt 密码编码器
     */
    public UserAdministrationService(
            UserAccountRepository userAccountRepository,
            PasswordEncoder passwordEncoder) {
        this.userAccountRepository = userAccountRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * 创建新用户，并可选择授予系统管理员角色。
     *
     * <p>用户名会去除首尾空白，密码在事务内立即转换为 BCrypt 哈希。唯一约束用于处理并发创建
     * 同名用户的竞态，客户端只会收到稳定的用户名冲突错误。</p>
     *
     * @param username 新用户登录名
     * @param rawPassword 新用户明文密码
     * @param systemAdministrator 是否授予系统管理员角色
     * @return 不含密码信息的新用户账号
     * @throws BusinessException 用户名重复时抛出
     */
    @Transactional
    public UserAccount createUser(String username, String rawPassword, boolean systemAdministrator) {
        String normalizedUsername = username.trim();
        if (userAccountRepository.findByUsername(normalizedUsername).isPresent()) {
            throw new BusinessException(ErrorCode.USER_ALREADY_EXISTS);
        }

        UUID userId = UUID.randomUUID();
        try {
            userAccountRepository.create(
                    userId,
                    normalizedUsername,
                    passwordEncoder.encode(rawPassword),
                    UserStatus.ACTIVE);
            if (systemAdministrator) {
                userAccountRepository.addSystemRole(userId, RoleCode.ADMIN);
            }
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(ErrorCode.USER_ALREADY_EXISTS);
        }
        return userAccountRepository.findById(userId)
                .orElseThrow(() -> new IllegalStateException("新建用户无法被重新读取"));
    }

    /**
     * 按唯一标识获取用户公开信息所需的账号数据。
     *
     * @param userId 用户唯一标识
     * @return 用户账号
     * @throws BusinessException 用户不存在时抛出
     */
    public UserAccount getUser(UUID userId) {
        return userAccountRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }
}
