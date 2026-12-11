package com.demo.travel.config;

import com.demo.travel.tool.AttractionTools;
import com.demo.travel.tool.WeatherTools;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.util.StringUtils;

import java.util.Map;

/**
 * Spring AI 配置：校验 LLM Key，构建四个 ChatClient —— workflow 规划（默认）、agent 工具、意图识别、历史摘要。
 */
@Slf4j
@Configuration
public class AiConfig {

    /** 历史摘要输出上限（token），配合 ≤300 字摘要要求，避免摘要调用耗时过长。 */
    private static final int SUMMARY_MAX_TOKENS = 512;

    /** LLM API Key（来自环境变量 LLM_API_KEY）。 */
    @Value("${spring.ai.openai.api-key:}")
    private String apiKey;

    /**
     * 启动时校验 LLM_API_KEY，缺失则启动失败并输出明确文案。
     */
    @PostConstruct
    void validateApiKey() {
        if (!StringUtils.hasText(apiKey)) {
            throw new IllegalStateException("缺少环境变量 LLM_API_KEY，请在启动前设置");
        }
        log.info("LLM API Key 已配置，长度={}", apiKey.length());
    }

    /**
     * 构建带系统提示的 ChatClient（事实由 Java 打包进 Prompt，模型侧不调用工具）。
     *
     * @param builder ChatClient 构建器（由 Spring AI 自动配置提供）
     * @return ChatClient
     */
    @Bean
    @Primary
    public ChatClient chatClient(ChatClient.Builder builder) {
        return builder
                .defaultSystem("""
                        你是旅游规划助手，负责根据系统提供的事实输出 JSON 格式的行程方案。
                        规则：
                        1. 系统已在用户消息中提供城市、天数、天气、候选景点与注意事项；不要增加或删除系统给定的事实。
                        2. 景点只能从候选列表中选取，名称必须与候选完全一致。
                        3. 注意事项（tips）由系统确定，tips 字段必须原样输出，并在 rawText 中自然融入，不得增删。
                        4. 只输出 JSON 对象，不要输出 Markdown 代码块或额外解释。
                        """)
                .build();
    }

    @Bean
    public ChatClient chatClientTools(ChatClient.Builder builder, WeatherTools weatherTools, AttractionTools attractionTools) {
        return builder
                .defaultSystem("""
                        你是旅游规划助手。需要天气或景点事实时必须调用提供的工具获取，不要编造数据；
                                                用户消息中已提供天气文本时优先采用用户文本。
                        """)
                .defaultTools(weatherTools, attractionTools)
                .build();
    }

    /**
     * 意图识别专用 ChatClient：温度 0、关闭思考，只输出结构化 JSON。
     *
     * @param builder ChatClient 构建器（由 Spring AI 自动配置提供）
     * @return 意图识别 ChatClient
     */
    @Bean
    public ChatClient chatClientIntent(ChatClient.Builder builder) {
        return builder
                .defaultSystem("""
                        你是意图识别器，只输出 JSON 对象，不要输出 Markdown 代码块或额外解释。
                        输出字段：
                        - intent：plan | weather | attraction | chat
                        - city：用户提到的城市（没有则为 null）
                        - days：游玩天数（整数 1–7，没有则为 null）
                        - weatherText：用户提供的天气描述原文（没有则为空字符串）
                        - reply：intent=chat 时，直接给出一段友好、简洁的中文回复（会被直接展示给用户，可自然引导到旅游话题）；intent=plan 且城市或天数缺失时，向用户追问所缺信息的一句话；其他情况为空字符串
                        判定规则：
                        1. 用户要求规划/安排行程（如“怎么玩”“行程”“路线”“玩几天”）→ plan；
                        2. 单纯问天气 → weather；问景点/美食/地点推荐 → attraction；其他闲聊 → chat；
                        3. city 与 days 只能从用户消息中提取，不要编造；中文数字要转成阿拉伯数字。
                        4. 友好引导用户进行旅游规划。
                        5. 若提供了【较早对话摘要】或【最近对话】，可据此补全当前消息缺失的城市、天数或天气，理解“改成 5 天”这类指代；历史中已回答过的问题不要重复回答。
                        """)
                .defaultOptions(OpenAiChatOptions.builder()
                        .temperature(0.0)
                        .extraBody(Map.of("enable_thinking", false)))
                .build();
    }

    /**
     * 历史摘要专用 ChatClient：温度 0、关闭思考、限制输出长度，只输出摘要正文。
     *
     * @param builder ChatClient 构建器（由 Spring AI 自动配置提供）
     * @return 历史摘要 ChatClient
     */
    @Bean
    public ChatClient chatClientSummary(ChatClient.Builder builder) {
        return builder
                .defaultSystem("""
                        你是旅行对话摘要器，把历史对话压缩成简短摘要。
                        要求：只输出摘要正文，不要代码块，不要额外解释。
                        必须保留：已确认的城市/天数/天气、用户偏好与约束、最近一次行程方案的结论、用户否决过的建议。
                        """)
                .defaultOptions(OpenAiChatOptions.builder()
                        .temperature(0.0)
                        .maxTokens(SUMMARY_MAX_TOKENS)
                        .extraBody(Map.of("enable_thinking", false)))
                .build();
    }
}
