package com.demo.travel.dto;

/**
 * 聊天请求。
 *
 * @param conversationId 会话 ID（可为空，为空时自动新建会话）
 * @param message        用户消息
 * @param deepThinking   是否开启深度思考（缺省 false，由构造器归一化）
 * @param stream         是否流式返回（缺省 true，由构造器归一化；false 时返回调试 JSON）
 */
public record ChatRequest(Long conversationId, String message, Boolean deepThinking, Boolean stream) {

    /**
     * 归一化缺省值，避免调用方判空：deepThinking 缺省 false，stream 缺省 true。
     */
    public ChatRequest {
        if (deepThinking == null) {
            deepThinking = false;
        }
        if (stream == null) {
            stream = true;
        }
    }
}
