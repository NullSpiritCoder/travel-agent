package com.demo.travel.utils;

import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;

import java.util.concurrent.atomic.AtomicReference;

/**
 * 全局工具包
 */
public class GlobalUtil {

    private GlobalUtil() {
    }

    /**
     * 捕获流式响应中的 usage（仅末块携带）。
     *
     * @param response 响应块
     * @param usageRef usage 引用
     */
    public static void captureUsage(ChatResponse response, AtomicReference<Usage> usageRef) {
        if (response != null && response.getMetadata() != null && response.getMetadata().getUsage() != null) {
            usageRef.set(response.getMetadata().getUsage());
        }
    }
}
