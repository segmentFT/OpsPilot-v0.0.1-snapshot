package com.example.opspilot.knowledge.domain;

/**
 * 知识文档的导入处理状态。
 *
 * <p>状态从待处理进入处理中，成功后进入就绪，异常时进入失败。失败文档可以通过重试接口重新回到待处理状态。</p>
 */
public enum DocumentStatus {
    /** 文件和元数据已经保存，等待后台工作线程领取。 */
    PENDING,
    /** 后台任务正在解析、切分或生成向量。 */
    PROCESSING,
    /** 文本块和向量已经完整写入数据库，可以用于后续检索。 */
    READY,
    /** 导入过程失败，失败原因已经以安全摘要形式保存。 */
    FAILED
}
