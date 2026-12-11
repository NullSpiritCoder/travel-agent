package com.demo.travel.dto;

/**
 * 创建会话请求。
 *
 * @param firstMessage 首条消息内容（用于生成会话标题，可为空）
 */
public record CreateConversationRequest(String firstMessage) {
}
