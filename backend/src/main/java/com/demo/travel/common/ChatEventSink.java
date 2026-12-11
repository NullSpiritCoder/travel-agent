package com.demo.travel.common;

import java.util.List;

/**
 * 聊天事件输出通道：SSE 流式与调试 JSON 两种实现共用同一套编排逻辑。
 */
public interface ChatEventSink {

    /**
     * 输出状态提示（如“正在整理历史对话”），前端以临时文案展示，不落库。
     *
     * @param text 状态文案
     */
    void status(String text);

    /**
     * 输出意图元信息。
     *
     * @param intent 意图：plan / weather / attraction / chat
     */
    void meta(String intent);

    /**
     * 输出规则引擎生成的注意事项（仅 plan 意图）。
     *
     * @param tips 注意事项列表
     */
    void tips(List<String> tips);

    /**
     * 输出正文增量。
     *
     * @param text 增量文本（Markdown）
     */
    void delta(String text);

    /**
     * 输出结束事件。
     *
     * @param conversationId 落库会话 ID
     * @param elapsedMs      总耗时（毫秒）
     */
    void done(Long conversationId, long elapsedMs);

    /**
     * 输出错误事件。
     *
     * @param code    业务错误码
     * @param message 错误提示
     */
    void error(String code, String message);
}
