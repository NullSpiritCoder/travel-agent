package com.demo.travel.service;

import com.demo.travel.common.ChatEventSink;
import com.demo.travel.dto.ChatRequest;

/**
 * 聊天统一入口编排：意图识别 → 分支（workflow 规划 / agent 助手）→ 事件输出与落库。
 */
public interface ChatEntryService {

    /**
     * 处理一条聊天消息，通过事件通道输出元信息、tips、正文与结束事件（同步执行，由调用方决定线程）。
     *
     * @param request 聊天请求
     * @param userId  当前登录用户 ID
     * @param sink    事件通道（SSE 或调试收集器）
     */
    void handle(ChatRequest request, Long userId, ChatEventSink sink);
}
