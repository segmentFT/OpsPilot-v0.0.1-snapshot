package com.example.opspilot.common.module;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 默认应用模块目录单元测试。
 *
 * <p>该测试保护第一实现步骤建立的模块边界，防止后续修改时遗漏核心模块或引入重复标识。</p>
 */
class DefaultApplicationModuleCatalogTests {

    private final ApplicationModuleCatalog moduleCatalog = new DefaultApplicationModuleCatalog();

    /**
     * 验证九个核心业务模块均已登记，且模块英文标识保持唯一。
     */
    @Test
    void shouldExposeAllCoreModulesWithUniqueCodes() {
        var modules = moduleCatalog.listModules();
        Set<String> moduleCodes = modules.stream()
                .map(ApplicationModuleDescriptor::code)
                .collect(Collectors.toSet());

        assertThat(modules).hasSize(9);
        assertThat(moduleCodes)
                .containsExactlyInAnyOrder(
                        "auth",
                        "project",
                        "knowledge",
                        "conversation",
                        "agent",
                        "tool",
                        "approval",
                        "incident",
                        "audit"
                );
        assertThat(modules)
                .filteredOn(module -> module.code().equals("auth")
                        || module.code().equals("knowledge")
                        || module.code().equals("agent")
                        || module.code().equals("tool")
                                || module.code().equals("approval")
                                || module.code().equals("conversation")
                                || module.code().equals("audit"))
                .allMatch(module -> module.status() == ApplicationModuleStatus.IMPLEMENTED);
        assertThat(modules)
                .filteredOn(module -> !module.code().equals("auth")
                        && !module.code().equals("knowledge")
                        && !module.code().equals("agent")
                        && !module.code().equals("tool")
                        && !module.code().equals("approval")
                        && !module.code().equals("conversation")
                        && !module.code().equals("audit"))
                .allMatch(module -> module.status() == ApplicationModuleStatus.SKELETON_READY);
    }
}
