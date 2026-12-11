package com.demo.travel.controller;

import com.demo.travel.common.ApiResponse;
import com.demo.travel.common.CollectingSink;
import com.demo.travel.common.SseEventSink;
import com.demo.travel.config.AuthInterceptor;
import com.demo.travel.dto.ChatRequest;
import com.demo.travel.service.ChatEntryService;
import com.demo.travel.vo.ChatReply;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 聊天统一入口：默认 SSE 流式返回（status/meta/tips/delta/done/error）；stream=false 返回调试 JSON。
 */
@Slf4j
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ChatController {

    /** SSE 超时时间（毫秒），覆盖深度思考的长耗时。 */
    private static final long SSE_TIMEOUT_MS = 300_000L;

    /** 聊天统一编排服务。 */
    private final ChatEntryService chatEntryService;

    /** 虚拟线程执行器：SSE 编排在独立线程执行，不阻塞容器线程。 */
    private final ExecutorService chatExecutor = Executors.newVirtualThreadPerTaskExecutor();

    /**
     * 处理用户消息：默认 SSE 流式；stream=false 时同步返回 ChatReply 便于调试。
     *
     * @param request     聊天请求（conversationId 可为空）
     * @param httpRequest HTTP 请求（取拦截器写入的当前用户）
     * @return SSE（SseEmitter）或统一包装的调试回复
     */
    @PostMapping("/chat")
    public Object chat(@RequestBody ChatRequest request, HttpServletRequest httpRequest) {
        Long userId = (Long) httpRequest.getAttribute(AuthInterceptor.ATTR_USER_ID);
        log.info("chat 请求: userId={}, conversationId={}, deepThinking={}, stream={}",
                userId, request.conversationId(), request.deepThinking(), request.stream());
        if (!request.stream()) {
            CollectingSink sink = new CollectingSink();
            chatEntryService.handle(request, userId, sink);
            if (sink.failed()) {
                return ApiResponse.error(sink.errorCode(), sink.errorMessage());
            }
            ChatReply reply = sink.toReply();
            log.info("chat 调试模式出参: conversationId={}, intent={}, 正文 {} 字, 耗时 {}ms",
                    reply.conversationId(), reply.intent(), reply.rawText().length(), reply.elapsedMs());
            return ApiResponse.success(reply);
        }
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        chatExecutor.execute(() -> {
            try {
                chatEntryService.handle(request, userId, new SseEventSink(emitter));
            } catch (Throwable e) {
                log.error("SSE 处理异常", e);
                emitter.completeWithError(e);
            }
        });
        return emitter;
    }

    /**
     * 关闭虚拟线程执行器。
     */
    @PreDestroy
    void shutdown() {
        chatExecutor.shutdown();
    }
}
