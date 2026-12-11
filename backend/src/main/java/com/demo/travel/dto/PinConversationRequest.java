package com.demo.travel.dto;

/**
 * 会话置顶设置请求。
 *
 * @param pinned true=置顶，false=取消置顶（不能为空）
 */
public record PinConversationRequest(Boolean pinned) {
}
