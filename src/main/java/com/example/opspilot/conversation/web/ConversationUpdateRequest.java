package com.example.opspilot.conversation.web;

/**
 * 会话元数据修改请求。
 *
 * @param title 新标题；不传或传空值时表示不修改标题
 * @param archived 是否归档；不传时表示不修改归档状态
 */
public record ConversationUpdateRequest(String title, Boolean archived) {
}
