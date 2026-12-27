package com.example.opspilot.auth.service;

import com.example.opspilot.auth.config.SecurityProperties;
import com.example.opspilot.auth.repository.UserAccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 在明确启用时为空数据库创建首次系统管理员。
 *
 * <p>该机制用于解决系统首次部署时没有管理员可调用受保护用户接口的问题。只要数据库中已经存在用户，
 * 初始化器就不会创建账号；完成首次创建后应立即关闭开关并清除环境中的明文密码。</p>
 */
@Component
public class BootstrapAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminInitializer.class);

    private final SecurityProperties securityProperties;
    private final UserAccountRepository userAccountRepository;
    private final UserAdministrationService userAdministrationService;

    /**
     * 创建首次管理员初始化器。
     *
     * @param securityProperties 外部安全配置
     * @param userAccountRepository 用户账号仓储
     * @param userAdministrationService 用户管理服务
     */
    public BootstrapAdminInitializer(
            SecurityProperties securityProperties,
            UserAccountRepository userAccountRepository,
            UserAdministrationService userAdministrationService) {
        this.securityProperties = securityProperties;
        this.userAccountRepository = userAccountRepository;
        this.userAdministrationService = userAdministrationService;
    }

    /**
     * 应用启动完成后按配置检查并创建首次管理员。
     *
     * @param args 应用启动参数，本初始化流程不读取其中的业务值
     * @throws IllegalStateException 启用引导但未提供有效用户名或密码时抛出
     */
    @Override
    public void run(ApplicationArguments args) {
        SecurityProperties.BootstrapAdmin bootstrap = securityProperties.bootstrapAdmin();
        if (!bootstrap.enabled() || userAccountRepository.existsAnyUser()) {
            return;
        }
        if (!StringUtils.hasText(bootstrap.username()) || !StringUtils.hasText(bootstrap.password())) {
            throw new IllegalStateException("启用首次管理员引导时必须提供用户名和密码");
        }
        userAdministrationService.createUser(bootstrap.username(), bootstrap.password(), true);
        log.info("已创建首次系统管理员账号：{}，请关闭引导开关并清除明文密码", bootstrap.username());
    }
}
