package com.example.opspilot.common.module;

/**
 * 表示业务模块当前所处的建设状态。
 *
 * <p>状态只描述代码建设进度，不代表生产环境可用性。具体服务健康状态仍应通过
 * Actuator、监控指标和业务探针判断。</p>
 */
public enum ApplicationModuleStatus {
    /** 模块包边界和职责说明已经建立，但业务能力尚未实现。 */
    SKELETON_READY,
    /** 模块已经具备可供其他模块调用的首版业务能力。 */
    IMPLEMENTED
}
