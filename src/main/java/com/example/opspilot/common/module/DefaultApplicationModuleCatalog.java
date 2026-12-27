package com.example.opspilot.common.module;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * OpsPilot 默认应用模块目录。
 *
 * <p>该组件集中声明模块化单体的顶层业务边界。第一实现步骤只建立包结构和职责，
 * 因此各业务模块均处于骨架就绪状态；后续实现业务能力时应同步更新对应状态和文档。</p>
 */
@Component
public class DefaultApplicationModuleCatalog implements ApplicationModuleCatalog {

    private static final List<ApplicationModuleDescriptor> MODULES = List.of(
            implementedModule("auth", "认证授权", "负责用户身份认证、角色授权和访问令牌管理"),
            module("project", "项目管理", "负责项目、服务以及用户可访问数据范围"),
            implementedModule("knowledge", "知识库", "负责文档元数据、内容处理、向量索引和知识检索"),
            implementedModule("conversation", "会话管理", "负责对话、消息以及会话历史持久化"),
            implementedModule("agent", "Agent 编排", "负责故障分析流程、模型交互和回答组装"),
            implementedModule("tool", "工具中心", "负责工具定义、参数契约、权限校验和执行适配边界"),
            implementedModule("approval", "审批管理", "负责高风险操作的审批状态和幂等执行边界"),
            module("incident", "故障工单", "负责故障记录、处置进展和历史工单查询"),
            implementedModule("audit", "审计管理", "负责安全事件、管理操作和关键业务行为追溯")
    );

    /**
     * 返回工程中已经声明的全部业务模块。
     *
     * <p>{@link List#of(Object[])} 创建的列表不可修改，调用方不能在运行期间改变模块定义。</p>
     *
     * @return 不可修改的模块描述列表
     */
    @Override
    public List<ApplicationModuleDescriptor> listModules() {
        return MODULES;
    }

    /**
     * 创建一个处于骨架就绪状态的模块描述。
     *
     * @param code 模块英文标识
     * @param name 模块中文名称
     * @param responsibility 模块职责说明
     * @return 骨架就绪的模块描述对象
     */
    private static ApplicationModuleDescriptor module(String code, String name, String responsibility) {
        return new ApplicationModuleDescriptor(
                code,
                name,
                responsibility,
                ApplicationModuleStatus.SKELETON_READY
        );
    }

    /**
     * 创建一个已经具备首版业务能力的模块描述。
     *
     * @param code 模块英文标识
     * @param name 模块中文名称
     * @param responsibility 模块职责说明
     * @return 已实现首版能力的模块描述对象
     */
    private static ApplicationModuleDescriptor implementedModule(
            String code,
            String name,
            String responsibility) {
        return new ApplicationModuleDescriptor(
                code,
                name,
                responsibility,
                ApplicationModuleStatus.IMPLEMENTED
        );
    }
}
