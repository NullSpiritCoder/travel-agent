package com.demo.travel.common;

import com.demo.travel.vo.ChatReply;

import java.util.List;

/**
 * 调试通道：收集事件并在同步处理结束后组装 ChatReply。
 */
public class CollectingSink implements ChatEventSink {

    /** 正文累积。 */
    private final StringBuilder text = new StringBuilder();

    /** 意图。 */
    private String intent;

    /** 注意事项。 */
    private List<String> tips = List.of();

    /** 错误码；非空表示处理失败。 */
    private String errorCode;

    /** 错误提示。 */
    private String errorMessage;

    /** 会话 ID。 */
    private Long conversationId;

    /** 总耗时。 */
    private long elapsedMs;

    @Override
    public void status(String text) {
        // 调试 JSON 模式不保留临时状态文案
    }

    @Override
    public void meta(String intentValue) {
        this.intent = intentValue;
    }

    @Override
    public void tips(List<String> tipList) {
        this.tips = tipList == null ? List.of() : tipList;
    }

    @Override
    public void delta(String chunk) {
        text.append(chunk);
    }

    @Override
    public void done(Long id, long elapsed) {
        this.conversationId = id;
        this.elapsedMs = elapsed;
    }

    @Override
    public void error(String code, String message) {
        this.errorCode = code;
        this.errorMessage = message;
    }

    /**
     * 是否处理失败。
     *
     * @return 是否失败
     */
    public boolean failed() {
        return errorCode != null;
    }

    /**
     * 获取错误码。
     *
     * @return 错误码
     */
    public String errorCode() {
        return errorCode;
    }

    /**
     * 获取错误提示。
     *
     * @return 错误提示
     */
    public String errorMessage() {
        return errorMessage;
    }

    /**
     * 组装调试回复。
     *
     * @return 调试回复
     */
    public ChatReply toReply() {
        return new ChatReply(conversationId, intent, tips, text.toString(), elapsedMs);
    }
}
