package com.example.opspilot.common.module;

/**
 * 描述模块化单体中的一个业务模块。
 *
 * <p>该对象是稳定的工程元数据，只记录模块标识、中文名称、职责和建设状态。
 * 模块间协作仍需通过明确的服务接口完成，不能把该描述对象当作服务定位或动态路由配置。</p>
 *
 * @param code 模块的英文唯一标识，与顶层 Java 包名保持一致
 * @param name 面向开发人员展示的中文模块名称
 * @param responsibility 模块承担的核心业务职责
 * @param status 模块当前建设状态
 */
public record ApplicationModuleDescriptor(
        String code,
        String name,
        String responsibility,
        ApplicationModuleStatus status) {
}
