package com.demo.travel.common;

import com.alibaba.fastjson2.JSON;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SSE 事件通道：把聊天事件写成 Server-Sent Events（命名事件 + JSON 数据）。
 */
public class SseEventSink implements ChatEventSink {

    /** SSE 发射器。 */
    private final SseEmitter emitter;

    /**
     * 构造 SSE 通道。
     *
     * @param emitter SSE 发射器
     */
    public SseEventSink(SseEmitter emitter) {
        this.emitter = emitter;
    }

    @Override
    public void status(String text) {
        send("status", Map.of("text", text));
    }

    @Override
    public void meta(String intent) {
        send("meta", Map.of("intent", intent));
    }

    @Override
    public void tips(List<String> tips) {
        send("tips", Map.of("tips", tips));
    }

    @Override
    public void delta(String text) {
        send("delta", Map.of("text", text));
    }

    @Override
    public void done(Long conversationId, long elapsedMs) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("conversationId", conversationId);
        data.put("finishReason", "stop");
        data.put("elapsedMs", elapsedMs);
        send("done", data);
        emitter.complete();
    }

    @Override
    public void error(String code, String message) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("code", code);
        data.put("message", message);
        send("error", data);
        emitter.complete();
    }

    /**
     * 发送单个命名事件；客户端断开时抛出异常，通知编排层停止生成。
     *
     * @param name 事件名
     * @param data 事件数据
     */
    private void send(String name, Object data) {
        try {
            emitter.send(SseEmitter.event().name(name).data(JSON.toJSONString(data)));
        } catch (IOException | IllegalStateException e) {
            throw new IllegalStateException("SSE 发送失败: " + name, e);
        }
    }
}
