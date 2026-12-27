package com.example.opspilot.common.module;

import java.util.List;

/**
 * 定义应用模块目录的读取接口。
 *
 * <p>其他组件通过该接口读取模块元数据，从而避免依赖具体目录实现。
 * 当前目录由代码静态维护，后续即使增加架构扫描或构建期校验，也不需要修改调用方。</p>
 */
public interface ApplicationModuleCatalog {

    /**
     * 返回应用中定义的全部业务模块。
     *
     * @return 按工程约定顺序排列的只读模块列表
     */
    List<ApplicationModuleDescriptor> listModules();
}
