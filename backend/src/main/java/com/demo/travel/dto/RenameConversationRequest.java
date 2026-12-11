package com.demo.travel.dto;

/**
 * 修改会话标题请求。
 *
 * @param title 新标题（去首尾空白后不能为空，超长截断为 100 字）
 */
public record RenameConversationRequest(String title) {
}
