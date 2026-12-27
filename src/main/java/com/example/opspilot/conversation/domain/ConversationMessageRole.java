package com.example.opspilot.conversation.domain;

/**
 * 会话消息角色。
 *
 * <p>角色值与数据库约束保持一致。当前 Agent 对外展示用户消息和助手消息，
 * 系统消息和工具消息为后续工具调用审计预留。</p>
 */
public enum ConversationMessageRole {
    /** 系统初始化或安全策略消息。 */
    SYSTEM,
    /** 用户提交的故障问题。 */
    USER,
    /** Agent 生成的回答。 */
    ASSISTANT,
    /** 工具执行结果或工具调用摘要。 */
    TOOL
}
