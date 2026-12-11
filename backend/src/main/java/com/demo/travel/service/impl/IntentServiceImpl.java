package com.demo.travel.service.impl;

import com.alibaba.fastjson2.JSONObject;
import com.demo.travel.service.IntentService;
import com.demo.travel.vo.IntentResult;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.Set;

/**
 * 意图识别实现：单次结构化 LLM 调用抽取意图与规划槽位，解析失败重试一次，仍失败兜底为 chat。
 * 历史对话（摘要 + 未压缩原文）由 HistoryService 组装后以提示词块注入，支持跨轮补槽与指代理解。
 */
@Slf4j
@Service
public class IntentServiceImpl implements IntentService {

    /** 合法意图集合。 */
    private static final Set<String> VALID_INTENTS = Set.of("plan", "weather", "attraction", "chat");

    /** 兜底意图（识别失败时按闲聊处理，交给 agent 分支回答）。 */
    private static final String DEFAULT_INTENT = "chat";

    /** 最大尝试次数（首次解析失败带提醒重试 1 次）。 */
    private static final int MAX_ATTEMPTS = 2;

    /** 首次失败后追加的 JSON 约束提醒。 */
    private static final String JSON_REMINDER =
            "\n\n请严格只输出符合字段要求的 JSON 对象，不要输出 Markdown 代码块或额外说明。";

    /** 日志截断长度。 */
    private static final int LOG_TEXT_LIMIT = 200;

    /** 意图识别专用的 ChatClient（温度 0，关闭思考）。 */
    @Resource
    private ChatClient chatClientIntent;

    /**
     * 识别用户消息的意图与槽位。
     *
     * @param message      用户消息
     * @param historyBlock 历史提示词块（可为空串）
     * @return 意图识别结果
     */
    @Override
    public IntentResult recognize(String message, String historyBlock) {
        log.info("意图识别 入参: message={}, 历史块 {} 字", truncate(message),
                historyBlock == null ? 0 : historyBlock.length());
        long startedAt = System.currentTimeMillis();
        String base = StringUtils.hasText(historyBlock)
                ? historyBlock + "当前用户消息：" + message
                : message;
        String prompt = base;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                ChatResponse response = chatClientIntent.prompt().user(prompt).call().chatResponse();
                if (response.getMetadata() != null && response.getMetadata().getUsage() != null) {
                    log.info("意图识别 tokens: prompt={}, completion={}, 耗时={}ms",
                            response.getMetadata().getUsage().getPromptTokens(),
                            response.getMetadata().getUsage().getCompletionTokens(),
                            System.currentTimeMillis() - startedAt);
                }
                String text = response.getResult().getOutput().getText();
                log.info("意图识别 原始输出: {}", text);
                IntentResult result = parse(text);
                log.info("意图识别 出参: intent={}, city={}, days={}, weatherText={}, reply={}",
                        result.intent(), result.city(), result.days(), result.weatherText(), result.reply());
                return result;
            } catch (Exception e) {
                log.warn("意图识别失败（第 {}/{} 次）: {}", attempt, MAX_ATTEMPTS, e.getMessage());
                prompt = base + JSON_REMINDER;
            }
        }
        log.warn("意图识别重试后仍失败，兜底为 chat 意图");
        return new IntentResult(DEFAULT_INTENT, null, null, "", "");
    }

    /**
     * 解析模型输出为意图结果，未知意图归为 chat。
     *
     * @param text 模型原始输出
     * @return 意图结果
     */
    private IntentResult parse(String text) {
        JSONObject json = JSONObject.parseObject(stripCodeFence(text));
        if (json == null) {
            throw new IllegalArgumentException("意图识别输出为空");
        }
        String intent = json.getString("intent");
        intent = StringUtils.hasText(intent) ? intent.trim().toLowerCase(Locale.ROOT) : DEFAULT_INTENT;
        if (!VALID_INTENTS.contains(intent)) {
            log.warn("意图识别返回未知意图“{}”，按 {} 处理", intent, DEFAULT_INTENT);
            intent = DEFAULT_INTENT;
        }
        String city = json.getString("city");
        String weatherText = json.getString("weatherText");
        String reply = json.getString("reply");
        return new IntentResult(intent,
                StringUtils.hasText(city) ? city.trim() : null,
                json.getInteger("days"),
                weatherText == null ? "" : weatherText.trim(),
                reply == null ? "" : reply.trim());
    }

    /**
     * 去除模型偶发输出的 Markdown 代码块围栏。
     *
     * @param text 模型原始输出
     * @return 去除围栏后的文本
     */
    private String stripCodeFence(String text) {
        String trimmed = text == null ? "" : text.trim();
        if (!trimmed.startsWith("```")) {
            return trimmed;
        }
        int firstNewline = trimmed.indexOf('\n');
        int lastFence = trimmed.lastIndexOf("```");
        if (firstNewline < 0 || lastFence <= firstNewline) {
            return trimmed;
        }
        return trimmed.substring(firstNewline + 1, lastFence).trim();
    }

    /**
     * 截断过长文本用于日志输出。
     *
     * @param text 文本
     * @return 截断后的文本
     */
    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= LOG_TEXT_LIMIT ? text : text.substring(0, LOG_TEXT_LIMIT) + "...";
    }
}
