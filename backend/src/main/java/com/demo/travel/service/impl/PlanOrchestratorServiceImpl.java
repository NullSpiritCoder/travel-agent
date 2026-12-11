package com.demo.travel.service.impl;

import com.alibaba.fastjson2.JSONObject;
import com.demo.travel.common.PlanException;
import com.demo.travel.provider.AttractionProvider;
import com.demo.travel.provider.WeatherProvider;
import com.demo.travel.provider.WeatherUnavailableException;
import com.demo.travel.provider.model.Attraction;
import com.demo.travel.provider.model.DailyWeather;
import com.demo.travel.provider.model.WalkingLevel;
import com.demo.travel.service.PlanOrchestratorService;
import com.demo.travel.service.RuleEngineService;
import com.demo.travel.utils.GlobalUtil;
import com.demo.travel.vo.DailyPlan;
import com.demo.travel.vo.PlanResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 规划编排实现：Java 负责事实打包（天气/候选景点/tips）与校验兜底；LLM 只负责组织正文。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlanOrchestratorServiceImpl implements PlanOrchestratorService {

    /** LLM 最大尝试次数（校验失败带反馈重试 1 次）。 */
    private static final int MAX_ATTEMPTS = 2;

    /** 无候选景点时的引导文案。 */
    private static final String NO_ATTRACTION_GUIDE = "未找到景点，请更换城市";

    /** 天气摘要缺失时的占位文案。 */
    private static final String MISSING_WEATHER_SUMMARY = "天气信息缺失";

    /** LLM 不可用时的提示文案。 */
    private static final String LLM_UNAVAILABLE = "LLM 服务暂不可用，请稍后重试";

    /** JSON 输出约束补充（首次解析失败时追加）。 */
    private static final String JSON_ONLY_REMINDER =
            "\n\n请严格只输出符合字段要求的 JSON 对象，不要输出 Markdown 代码块或额外说明。";

    /** 流式正文模式的系统提示：覆盖默认 JSON 规则，只输出 Markdown 正文。 */
    private static final String TEXT_SYSTEM_PROMPT =
            "你是旅游规划助手，负责根据系统提供的事实输出一篇完整的中文行程（Markdown 正文）。不要输出 JSON。";

    /** 规划专用 ChatClient（@Primary，默认 JSON 系统提示）。 */
    private final ChatClient chatClient;

    /** 天气数据提供者。 */
    private final WeatherProvider weatherProvider;

    /** 景点数据提供者。 */
    private final AttractionProvider attractionProvider;

    /** 规则引擎。 */
    private final RuleEngineService ruleEngineService;

    /**
     * 准备规划事实：候选景点、天气、tips、天气摘要，并按校验开关只构建实际使用的一套提示词。
     *
     * @param city              城市名称
     * @param days              游玩天数
     * @param weatherText       用户提供的天气文本（可为空串）
     * @param message           用户原始消息
     * @param historyBlock      历史对话提示词块（可为空串；非空时前置到提示词）
     * @param validationEnabled 校验开关：true 构建 JSON 提示词，false 构建 Markdown 正文提示词
     * @return 规划准备结果
     */
    @Override
    public PlanPreparation prepare(String city, int days, String weatherText, String message,
                                   String historyBlock, boolean validationEnabled) {
        log.info("规划准备 入参: city={}, days={}, weatherText={}, message={}, 历史块={} 字, validationEnabled={}",
                city, days, weatherText, message, historyBlock == null ? 0 : historyBlock.length(), validationEnabled);
        //城市景点数据
        List<Attraction> candidates = attractionProvider.listByCity(city);
        if (candidates.isEmpty()) {
            throw PlanException.planFailed(NO_ATTRACTION_GUIDE);
        }
        List<String> userSpecified = candidates.stream()
                .map(Attraction::name)
                .filter(message::contains)
                .toList();
        //用户提供的天气数据
        String normalizedWeatherText = weatherText == null ? "" : weatherText.strip();
        //获取天气
        List<DailyWeather> forecast = StringUtils.hasText(normalizedWeatherText)
                ? List.of() : fetchForecast(city, days);
        RuleEngineService.PlanContext context = new RuleEngineService.PlanContext(
                city, days, candidates, userSpecified, forecast, normalizedWeatherText);
        //注意事项
        List<String> tips = ruleEngineService.generateTips(context);
        String weatherSummary = buildWeatherSummary(context);
        String prompt = validationEnabled
                ? buildJsonPrompt(message, historyBlock, context, tips, weatherSummary)
                : buildTextPrompt(message, historyBlock, context, tips, weatherSummary);
        log.info("规划准备 出参: city={}, days={}, candidates={}, 天气来源={}, tips={} 条, 提示词模式={}",
                city, days, candidates.size(),
                StringUtils.hasText(normalizedWeatherText) ? "用户文本" : "天气服务",
                tips.size(), validationEnabled ? "JSON" : "Markdown");
        return new PlanPreparation(city, days, weatherSummary, tips, context, message, prompt);
    }

    /**
     * 流式生成行程正文（校验关闭模式）。
     *
     * @param preparation  规划准备结果
     * @param deepThinking 是否开启深度思考
     * @return 正文增量流
     */
    @Override
    public Flux<String> streamPlanText(PlanPreparation preparation, boolean deepThinking) {
        return Flux.defer(() -> {
            long startedAt = System.currentTimeMillis();
            log.info("规划流式调用: city={}, days={}, deepThinking={}", preparation.city(), preparation.days(), deepThinking);
            log.info("prompt data: {}", preparation.prompt());
            AtomicReference<Usage> usageRef = new AtomicReference<>();
            return chatClient.prompt()
                    .system(TEXT_SYSTEM_PROMPT)
                    .user(preparation.prompt())
                    .options(answerOptions(deepThinking))
                    .stream()
                    .chatResponse()
                    .doOnNext(response -> GlobalUtil.captureUsage(response, usageRef))
                    .filter(response -> response.getResult() != null
                            && StringUtils.hasText(response.getResult().getOutput().getText()))
                    .map(response -> response.getResult().getOutput().getText())
                    .doOnComplete(() -> logUsage("规划流式", usageRef.get(), startedAt));
        });
    }

    /**
     * 结构化生成并校验/兜底（校验开启模式，非流式）。
     *
     * @param preparation  规划准备结果
     * @param deepThinking 是否开启深度思考
     * @return 最终正文（rawText）
     */
    @Override
    public String generateValidated(PlanPreparation preparation, boolean deepThinking) {
        log.info("规划校验模式调用: city={}, days={}, deepThinking={}", preparation.city(), preparation.days(), deepThinking);
        log.info("prompt data: {}", preparation.prompt());
        PlanResponse plan = requestPlanWithRetry(preparation.prompt(), preparation.context(), deepThinking);
        String rawText = StringUtils.hasText(plan.rawText())
                ? plan.rawText() : buildFallbackRawText(preparation.context(), plan,
                preparation.tips(), preparation.weatherSummary());
        log.info("规划校验模式完成: 正文 {} 字", rawText.length());
        log.info("LLM response: {}", rawText);
        return rawText;
    }

    /**
     * 获取每日预报；天气服务不可用时降级为空列表。
     *
     * @param city 城市
     * @param days 天数
     * @return 每日预报
     */
    private List<DailyWeather> fetchForecast(String city, int days) {
        try {
            return weatherProvider.getDailyForecast(city, days);
        } catch (WeatherUnavailableException e) {
            log.warn("天气服务不可用，降级处理: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * 构建天气摘要：用户提供则直接采用，否则由预报拼接。
     *
     * @param context 规划上下文
     * @return 天气摘要
     */
    private String buildWeatherSummary(RuleEngineService.PlanContext context) {
        if (StringUtils.hasText(context.weatherText())) {
            return context.weatherText();
        }
        if (context.forecast().isEmpty()) {
            return MISSING_WEATHER_SUMMARY;
        }
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < context.forecast().size(); i++) {
            DailyWeather day = context.forecast().get(i);
            parts.add("第" + (i + 1) + "天（" + day.date() + "）" + day.textDay()
                    + "，" + day.tempMin() + "~" + day.tempMax() + "℃");
        }
        return String.join("；", parts);
    }

    /**
     * 前置历史对话块（非空时）。
     *
     * @param prompt       提示词构建器
     * @param historyBlock 历史对话提示词块（可为空串）
     */
    private void appendHistoryBlock(StringBuilder prompt, String historyBlock) {
        if (StringUtils.hasText(historyBlock)) {
            prompt.append("【历史对话】\n").append(historyBlock).append('\n');
        }
    }

    /**
     * 打包事实部分（两套提示词共用）。
     *
     * @param message        用户原始消息
     * @param context        规划上下文
     * @param tips           注意事项
     * @param weatherSummary 天气摘要
     * @return 事实段落
     */
    private String buildFactSection(String message, RuleEngineService.PlanContext context,
                                    List<String> tips, String weatherSummary) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("用户消息：").append(message).append("\n\n");
        prompt.append("已确定事实（不得增加、删除或修改）：\n");
        prompt.append("- 城市：").append(context.city()).append('\n');
        prompt.append("- 天数：").append(context.days()).append('\n');
        prompt.append("- 天气：").append(weatherSummary).append('\n');
        if (!context.forecast().isEmpty()) {
            prompt.append("- 每日预报：\n");
            for (int i = 0; i < context.forecast().size(); i++) {
                DailyWeather day = context.forecast().get(i);
                prompt.append("  第").append(i + 1).append("天 ").append(day.date())
                        .append(" 白天").append(day.textDay()).append("，夜间").append(day.textNight())
                        .append("，").append(day.tempMin()).append("~").append(day.tempMax()).append("℃，")
                        .append("风向").append(day.windDirDay()).append("，风力").append(day.windScaleDay())
                        .append("级\n");
            }
        }
        prompt.append("- 候选景点（只能从下列选择，名称需完全一致）：\n");
        for (Attraction attraction : context.candidates()) {
            prompt.append("  · ").append(attraction.name())
                    .append("｜").append(attraction.type())
                    .append("｜").append(attraction.address())
                    .append("｜").append(attraction.outdoor() ? "室外" : "室内")
                    .append("｜步行强度").append(walkingLevelText(attraction.walkingLevel()))
                    .append('\n');
        }
        prompt.append(context.userSpecified().isEmpty()
                ? "- 用户点名景点：无\n"
                : "- 用户点名景点（必须安排）：" + String.join("、", context.userSpecified()) + "\n");
        prompt.append("- 注意事项（已确定，不得增加或删除）：").append(String.join("、", tips)).append("\n\n");
        return prompt.toString();
    }

    /**
     * 构建 Markdown 正文提示词（校验关闭模式）。
     *
     * @param message        用户原始消息
     * @param historyBlock   历史对话提示词块（可为空串）
     * @param context        规划上下文
     * @param tips           注意事项
     * @param weatherSummary 天气摘要
     * @return 提示词
     */
    private String buildTextPrompt(String message, String historyBlock, RuleEngineService.PlanContext context,
                                   List<String> tips, String weatherSummary) {
        StringBuilder prompt = new StringBuilder();
        appendHistoryBlock(prompt, historyBlock);
        prompt.append(buildFactSection(message, context, tips, weatherSummary));
        prompt.append("输出要求：\n");
        prompt.append("1) 输出一篇完整的中文行程正文（Markdown）：用标题分天（如 Day 1），天气用表格，")
                .append("每天用列表写明上午/下午安排，注意事项用列表汇总，可适量使用 emoji；\n");
        prompt.append("2) 每天安排 1–2 个景点（候选不足时除外），所有景点不重复且只能来自候选列表；\n");
        prompt.append("3) 降水日（当天天气含雨或雪）若仍安排了室外景点，在当天写出可改选室内备选的提示，")
                .append("并列出候选中的室内景点（如有）；\n");
        prompt.append("4) 注意事项必须全部自然融入正文的注意事项列表，不得增加或删除；\n");
        prompt.append("5) 只输出 Markdown 正文，不要输出 JSON，不要用代码块包裹，不要额外解释。");
        return prompt.toString();
    }

    /**
     * 构建 JSON 结构化提示词（校验开启模式）。
     *
     * @param message        用户原始消息
     * @param historyBlock   历史对话提示词块（可为空串）
     * @param context        规划上下文
     * @param tips           注意事项
     * @param weatherSummary 天气摘要
     * @return 提示词
     */
    private String buildJsonPrompt(String message, String historyBlock, RuleEngineService.PlanContext context,
                                   List<String> tips, String weatherSummary) {
        StringBuilder prompt = new StringBuilder();
        appendHistoryBlock(prompt, historyBlock);
        prompt.append(buildFactSection(message, context, tips, weatherSummary));
        prompt.append("输出要求：\n");
        prompt.append("1) dailyPlans 数量必须等于 ").append(context.days()).append(" 天，day 从 1 连续编号；\n");
        prompt.append("2) 每天安排 1–2 个景点（候选不足时除外），所有景点不重复且只能来自候选列表；\n");
        prompt.append("3) 降水日（当天天气含雨或雪）若仍安排了室外景点，在 routeNote 中提示可改选室内备选，")
                .append("并列出候选中的室内景点（如有）；\n");
        prompt.append("4) 为每个景点安排合理时间，routeNote 写明上午/下午安排；\n");
        prompt.append("5) rawText 使用 Markdown 输出完整中文行程：天气用表格、每日用小标题 + 列表、注意事项用列表，可适量使用 emoji；\n");
        prompt.append("6) tips 字段原样输出系统给定的注意事项；只输出 JSON 对象，字段：city、days、weatherSummary、")
                .append("dailyPlans[].day、dailyPlans[].attractions[].name/type/address、dailyPlans[].routeNote、tips、rawText。");
        return prompt.toString();
    }

    /**
     * 调用模型并通过规则引擎校验；违反约束时带反馈重试一次，仍违反则 Java 兜底纠正。
     *
     * @param prompt       基础提示词
     * @param context      规划上下文
     * @param deepThinking 是否开启深度思考
     * @return 合规方案
     */
    private PlanResponse requestPlanWithRetry(String prompt, RuleEngineService.PlanContext context,
                                              boolean deepThinking) {
        String currentPrompt = prompt;
        PlanResponse lastPlan = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                log.info("plan LLM 调用（第 {}/{} 次）", attempt, MAX_ATTEMPTS);
                long startedAt = System.currentTimeMillis();
                ChatResponse chatResponse = chatClient.prompt()
                        .user(currentPrompt)
                        .options(answerOptions(deepThinking))
                        .call().chatResponse();
                logUsage("plan LLM", chatResponse.getMetadata() == null
                        ? null : chatResponse.getMetadata().getUsage(), startedAt);
                String text = chatResponse.getResult().getOutput().getText();
                log.info("LLM res length: {}, text: {}", text == null ? 0 : text.length(), text);
                PlanResponse plan = JSONObject.parseObject(stripCodeFence(text), PlanResponse.class);
                lastPlan = plan;
                List<String> violations = ruleEngineService.validate(plan, context);
                if (violations.isEmpty()) {
                    return ruleEngineService.normalize(plan, context);
                }
                log.warn("plan 第 {} 次输出违反规则 {} 条: {}", attempt, violations.size(), violations);
                currentPrompt = prompt + "\n\n上一次输出未通过校验：\n- "
                        + String.join("\n- ", violations) + "\n请修正后重新输出完整 JSON。";
            } catch (Exception e) {
                log.warn("plan LLM 调用失败（第 {}/{} 次）: {}", attempt, MAX_ATTEMPTS, e.getMessage());
                currentPrompt = prompt + JSON_ONLY_REMINDER;
            }
        }
        if (lastPlan == null) {
            throw PlanException.planFailed(LLM_UNAVAILABLE);
        }
        log.warn("plan 重试后仍不合规，使用 Java 兜底纠正");
        return ruleEngineService.correct(lastPlan, context);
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

    /**
     * 输出 token 用量与耗时日志。
     *
     * @param scene     场景名
     * @param usage     token 用量（可为 null）
     * @param startedAt 开始时间戳
     */
    private void logUsage(String scene, Usage usage, long startedAt) {
        long elapsed = System.currentTimeMillis() - startedAt;
        if (usage == null) {
            log.info("{} 完成: 耗时={}ms（无 usage 统计）", scene, elapsed);
        } else {
            log.info("{} tokens: prompt={}, completion={}, 耗时={}ms", scene,
                    usage.getPromptTokens(), usage.getCompletionTokens(), elapsed);
        }
    }

    /**
     * 模型 rawText 为空时的兜底行程文本。
     *
     * @param context        规划上下文
     * @param plan           方案
     * @param tips           注意事项
     * @param weatherSummary 天气摘要
     * @return 行程文本
     */
    private String buildFallbackRawText(RuleEngineService.PlanContext context, PlanResponse plan,
                                        List<String> tips, String weatherSummary) {
        StringBuilder text = new StringBuilder();
        text.append("## ").append(context.city()).append(' ').append(context.days()).append(" 日游行程\n");
        text.append("\n### 天气\n").append(weatherSummary).append('\n');
        if (plan != null && plan.dailyPlans() != null) {
            for (DailyPlan day : plan.dailyPlans()) {
                text.append("\n### Day ").append(day.day()).append('\n');
                if (StringUtils.hasText(day.routeNote())) {
                    text.append(day.routeNote()).append('\n');
                } else if (day.attractions() != null) {
                    text.append(String.join("、", day.attractions().stream()
                            .map(attraction -> attraction.name()).toList())).append('\n');
                }
            }
        }
        if (tips != null && !tips.isEmpty()) {
            text.append("\n### 注意事项\n");
            for (String tip : tips) {
                text.append("- ").append(tip).append('\n');
            }
        }
        return text.toString();
    }

    /**
     * 步行强度的中文展示。
     *
     * @param level 步行强度
     * @return 中文文本
     */
    private String walkingLevelText(WalkingLevel level) {
        if (level == null) {
            return "未知";
        }
        return switch (level) {
            case LOW -> "低";
            case MEDIUM -> "中";
            case HIGH -> "高";
        };
    }
}
