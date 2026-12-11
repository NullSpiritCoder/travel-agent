package com.demo.travel.vo;

import java.util.List;

/**
 * 调试模式（stream=false）的聊天回复。
 *
 * @param conversationId 会话 ID
 * @param intent         识别出的意图
 * @param tips           注意事项（仅 plan 意图有）
 * @param rawText        正文（Markdown）
 * @param elapsedMs      总耗时（毫秒）
 */
public record ChatReply(Long conversationId, String intent, List<String> tips, String rawText, long elapsedMs) {
}
