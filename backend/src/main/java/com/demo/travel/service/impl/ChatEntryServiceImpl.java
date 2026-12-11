package com.demo.travel.service.impl;

import com.demo.travel.common.ChatEventSink;
import com.demo.travel.common.ErrorCode;
import com.demo.travel.common.PlanException;
import com.demo.travel.dto.ChatRequest;
import com.demo.travel.provider.WeatherProvider;
import com.demo.travel.provider.WeatherUnavailableException;
import com.demo.travel.service.ChatEntryService;
import com.demo.travel.service.ConversationService;
import com.demo.travel.service.HistoryService;
import com.demo.travel.service.HistoryService.HistoryContext;
import com.demo.travel.service.IntentService;
import com.demo.travel.service.PlanOrchestratorService;
import com.demo.travel.service.PlanOrchestratorService.PlanPreparation;
import com.demo.travel.utils.GlobalUtil;
import com.demo.travel.vo.IntentResult;
import jakarta.annotation.Resource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 聊天入口实现：意图识别后分流 —— 规划意图走 workflow 分支（支持流式/校验两种模式），
 * 天气 / 景点走 agent 分支（Spring AI 自动工具循环），闲聊直接采用意图识别生成的 reply（不二次调用模型）；
 * 各分支共用事件通道并统一落库。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatEntryServiceImpl implements ChatEntryService {

    /** 规划意图标识。 */
    private static final String INTENT_PLAN = "plan";

    /** 闲聊意图标识。 */
    private static final String INTENT_CHAT = "chat";

    /** 缺少城市/天数时的默认追问文案。 */
    private static final String CLARIFY_CITY_DAYS = "请告诉我城市和 1–7 天的游玩天数（例如：北京 3 天，小雨）";

    /** 天数越界时的追问文案。 */
    private static final String CLARIFY_DAYS = "游玩天数需在 1–7 天之间，请重新告诉我";

    /** 城市无法识别时的提示模板（参数：城市）。 */
    private static final String UNKNOWN_CITY = "无法识别城市：%s，请确认城市名称后重新告诉我";

    /** 空消息提示。 */
    private static final String EMPTY_MESSAGE = "请输入内容";

    /** 通用失败提示。 */
    private static final String SERVICE_UNAVAILABLE = "服务暂时不可用，请稍后重试";

    /** 历史压缩开始时的状态提示（SSE status 事件）。 */
    private static final String HISTORY_COMPRESSING = "正在整理历史对话…";

    /** 意图识别服务。 */
    private final IntentService intentService;

    /** 规划编排服务。 */
    private final PlanOrchestratorService planOrchestratorService;

    /** 会话业务（负责会话与消息落库）。 */
    private final ConversationService conversationService;

    /** 历史对话组装（摘要 + 未压缩原文，超阈值请求前同步压缩）。 */
    private final HistoryService historyService;

    /** 天气数据提供者（用于规划槽位的城市校验）。 */
    private final WeatherProvider weatherProvider;

    /** agent 分支 ChatClient（注册天气/景点工具，自动工具循环）。 */
    @Resource
    private ChatClient chatClientTools;

    /** 规划校验开关：false=流式不校验；true=JSON 结构化生成 + 校验兜底（非流式）。 */
    @Value("${plan.validation.enabled:false}")
    private boolean validationEnabled;

    /**
     * 处理一条聊天消息：意图识别 → 分支处理 → 落库 → 结束事件。
     *
     * @param request 聊天请求
     * @param userId  当前登录用户 ID
     * @param sink    事件通道
     */
    @Override
    public void handle(ChatRequest request, Long userId, ChatEventSink sink) {
        long startedAt = System.currentTimeMillis();
        String message = request == null ? null : request.message();
        if (!StringUtils.hasText(message)) {
            sink.error(ErrorCode.PLAN_FAILED.code(), EMPTY_MESSAGE);
            return;
        }
        boolean deepThinking = request.deepThinking();
        log.info("聊天入口 入参: userId={}, conversationId={}, message={}, deepThinking={}, stream={}",
                userId, request.conversationId(), message, deepThinking, request.stream());
        try {
            if (request.conversationId() != null) {
                conversationService.assertOwned(userId, request.conversationId());
            }
            HistoryContext history = historyService.build(request.conversationId(),
                    () -> sink.status(HISTORY_COMPRESSING));
            String historyBlock = history.promptBlock();
            IntentResult intent = intentService.recognize(message, historyBlock);
            sink.meta(intent.intent());
            if (INTENT_PLAN.equals(intent.intent())) {
                handlePlan(request, userId, message, intent, deepThinking, sink, startedAt, historyBlock);
            } else if (INTENT_CHAT.equals(intent.intent()) && StringUtils.hasText(intent.reply())) {
                handleChatReply(request, userId, message, intent.reply(), sink, startedAt);
            } else {
                handleAgent(request, userId, message, deepThinking, sink, startedAt, intent.intent(), historyBlock);
            }
        } catch (PlanException e) {
            log.warn("聊天处理失败: code={}, message={}", e.errorCode().code(), e.getMessage());
            sink.error(e.errorCode().code(), e.getMessage());
        } catch (Exception e) {
            log.error("聊天处理异常", e);
            sink.error(ErrorCode.PLAN_FAILED.code(), SERVICE_UNAVAILABLE);
        }
    }

    /**
     * 规划分支：槽位校验（不足直接追问）→ 准备事实 → tips 事件 → 流式或校验模式生成正文 → 落库。
     *
     * @param request      聊天请求
     * @param userId       当前登录用户 ID
     * @param message      用户消息
     * @param intent       意图识别结果
     * @param deepThinking 是否开启深度思考
     * @param sink         事件通道
     * @param startedAt    开始时间戳
     * @param historyBlock 历史提示词块（可为空串）
     */
    private void handlePlan(ChatRequest request, Long userId, String message, IntentResult intent, boolean deepThinking,
                            ChatEventSink sink, long startedAt, String historyBlock) {
        String slotError = checkSlots(intent);
        if (slotError != null) {
            log.info("规划槽位不足，直接追问: {}", slotError);
            sink.delta(slotError);
            finishExchange(request, userId, message, slotError, sink, startedAt);
            return;
        }
        PlanPreparation preparation = planOrchestratorService.prepare(
                intent.city(), intent.days(), intent.weatherText(), message, historyBlock, validationEnabled);
        log.info("规划准备完成: city={}, days={}, tips={} 条",
                preparation.city(), preparation.days(), preparation.tips().size());
        sink.tips(preparation.tips());

        if (validationEnabled) {
            String rawText = planOrchestratorService.generateValidated(preparation, deepThinking);
            log.info("规划（校验模式）生成完成: 正文 {} 字", rawText.length());
            sink.delta(rawText);
            finishExchange(request, userId, message, rawText, sink, startedAt);
            return;
        }
        StringBuilder text = new StringBuilder();
        planOrchestratorService.streamPlanText(preparation, deepThinking)
                .doOnNext(chunk -> {
                    text.append(chunk);
                    sink.delta(chunk);
                })
                .blockLast();
        log.info("规划（流式模式）生成完成: 正文 {} 字", text.length());
        finishExchange(request, userId, message, text.toString(), sink, startedAt);
    }

    /**
     * 闲聊分支：直接采用意图识别同一次调用生成的回复，避免二次模型调用；reply 为空时由上层兜底走 agent。
     *
     * @param request   聊天请求
     * @param userId    当前登录用户 ID
     * @param message   用户消息
     * @param reply     意图识别生成的友好回复
     * @param sink      事件通道
     * @param startedAt 开始时间戳
     */
    private void handleChatReply(ChatRequest request, Long userId, String message, String reply,
                                 ChatEventSink sink, long startedAt) {
        log.info("闲聊分支直出回复: 长度={}", reply.length());
        sink.delta(reply);
        finishExchange(request, userId, message, reply, sink, startedAt);
    }

    /**
     * agent 分支：模型经 Spring AI 自动工具循环取数并流式回答，回答落库。
     *
     * @param request      聊天请求
     * @param userId       当前登录用户 ID
     * @param message      用户消息
     * @param deepThinking 是否开启深度思考
     * @param sink         事件通道
     * @param startedAt    开始时间戳
     * @param intent       意图标识（仅用于日志）
     * @param historyBlock 历史提示词块（可为空串）
     */
    private void handleAgent(ChatRequest request, Long userId, String message, boolean deepThinking,
                             ChatEventSink sink, long startedAt, String intent, String historyBlock) {
        log.info("进入 agent 分支: intent={}", intent);
        StringBuilder text = new StringBuilder();
        AtomicReference<Usage> usageRef = new AtomicReference<>();
        chatClientTools.prompt()
                .user(composeUserMessage(historyBlock, message))
                .options(answerOptions(deepThinking))
                .stream()
                .chatResponse()
                .doOnNext(response -> GlobalUtil.captureUsage(response, usageRef))
                .filter(response -> response.getResult() != null
                        && StringUtils.hasText(response.getResult().getOutput().getText()))
                .map(response -> response.getResult().getOutput().getText())
                .doOnNext(chunk -> {
                    text.append(chunk);
                    sink.delta(chunk);
                })
                .blockLast();
        Usage usage = usageRef.get();
        log.info("agent 分支 tokens(最后一轮): prompt={}, completion={}, 总耗时={}ms（含工具轮次）",
                usage == null ? -1 : usage.getPromptTokens(),
                usage == null ? -1 : usage.getCompletionTokens(),
                System.currentTimeMillis() - startedAt);
        finishExchange(request, userId, message, text.toString(), sink, startedAt);
    }

    /**
     * 拼接 agent 分支的用户提示词：有历史块时前置历史块并标注当前消息，否则原样返回。
     *
     * @param historyBlock 历史提示词块（可为空串）
     * @param message      当前用户消息
     * @return 用户提示词
     */
    private String composeUserMessage(String historyBlock, String message) {
        return StringUtils.hasText(historyBlock) ? historyBlock + "当前用户消息：" + message : message;
    }

    /**
     * 校验规划槽位：城市缺失/无法识别、天数缺失/越界返回追问文案；通过返回 null。
     *
     * @param intent 意图识别结果
     * @return 追问文案；null 表示通过
     */
    private String checkSlots(IntentResult intent) {
        String city = intent.city();
        if (!StringUtils.hasText(city)) {
            return fallbackReply(intent, CLARIFY_CITY_DAYS);
        }
        List<String> cached = List.copyOf(weatherProvider.supportedCities());
        if (!cached.isEmpty()) {
            try {
                if (weatherProvider.findCity(city).isEmpty()) {
                    return String.format(UNKNOWN_CITY, city);
                }
            } catch (WeatherUnavailableException e) {
                log.warn("城市校验时天气服务不可用，跳过校验: {}", e.getMessage());
            }
        }
        Integer days = intent.days();
        if (days == null) {
            return fallbackReply(intent, CLARIFY_CITY_DAYS);
        }
        if (days < 1 || days > 7) {
            return CLARIFY_DAYS;
        }
        return null;
    }

    /**
     * 追问文案兜底：意图识别给了 reply 就用它，否则用固定文案。
     *
     * @param intent 意图识别结果
     * @param canned 固定文案
     * @return 追问文案
     */
    private String fallbackReply(IntentResult intent, String canned) {
        return StringUtils.hasText(intent.reply()) ? intent.reply() : canned;
    }

    /**
     * 统一落库并输出结束事件（plan 追问、规划正文、agent 回答共用）。
     *
     * @param request       聊天请求
     * @param userId        当前登录用户 ID
     * @param userMessage   用户消息
     * @param assistantText 助手回答
     * @param sink          事件通道
     * @param startedAt     开始时间戳
     */
    private void finishExchange(ChatRequest request, Long userId, String userMessage, String assistantText,
                                ChatEventSink sink, long startedAt) {
        Long conversationId = conversationService.saveExchange(userId, request.conversationId(), userMessage, assistantText);
        long elapsed = System.currentTimeMillis() - startedAt;
        log.info("聊天入口 完成: conversationId={}, elapsed={}ms, 回答 {} 字",
                conversationId, elapsed, assistantText.length());
        sink.done(conversationId, elapsed);
    }

    /**
     * 构建按请求合并的模型选项（Builder）：思考开关 + 流式 usage 统计。
     *
     * @param deepThinking 是否开启深度思考
     * @return 模型选项 Builder
     */
    private ChatOptions.Builder<?> answerOptions(boolean deepThinking) {
        return OpenAiChatOptions.builder()
                .extraBody(Map.of("enable_thinking", deepThinking))
                .streamOptions(OpenAiChatOptions.StreamOptions.builder().includeUsage(true).build());
    }
}
