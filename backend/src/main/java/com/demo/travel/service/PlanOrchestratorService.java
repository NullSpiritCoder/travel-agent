package com.demo.travel.service;

import reactor.core.publisher.Flux;

import java.util.List;

/**
 * 规划编排：准备事实（候选景点/天气/tips/提示词），按校验开关流式生成或结构化生成。
 */
public interface PlanOrchestratorService {

    /**
     * 准备规划事实：候选景点、天气、tips、天气摘要，并按校验开关只构建实际使用的一套提示词。
     *
     * @param city              城市名称（已由入口校验）
     * @param days              游玩天数（1–7，已由入口校验）
     * @param weatherText       用户提供的天气文本（可为空串；非空时不查天气服务）
     * @param message           用户原始消息（用于点名景点匹配与提示词）
     * @param historyBlock      历史对话提示词块（可为空串；非空时前置到提示词）
     * @param validationEnabled 校验开关：true 构建 JSON 提示词，false 构建 Markdown 正文提示词
     * @return 规划准备结果
     */
    PlanPreparation prepare(String city, int days, String weatherText, String message,
                            String historyBlock, boolean validationEnabled);

    /**
     * 流式生成行程正文（校验关闭模式），返回 Markdown 正文增量；R2–R3 仅由提示词约束。
     *
     * @param preparation  规划准备结果
     * @param deepThinking 是否开启深度思考
     * @return 正文增量流
     */
    Flux<String> streamPlanText(PlanPreparation preparation, boolean deepThinking);

    /**
     * 结构化生成并校验/兜底（校验开启模式，非流式）：JSON 输出 → R1–R2 校验重试 → Java 兜底纠正（R3 提示兜底）。
     *
     * @param preparation  规划准备结果
     * @param deepThinking 是否开启深度思考
     * @return 最终正文（rawText）
     */
    String generateValidated(PlanPreparation preparation, boolean deepThinking);

    /**
     * 规划准备结果。
     *
     * @param city           城市名称
     * @param days           游玩天数
     * @param weatherSummary 天气摘要
     * @param tips           规则引擎生成的注意事项
     * @param context        规则引擎上下文（校验/兜底用）
     * @param message        用户原始消息
     * @param prompt         规划提示词（按校验开关构建：Markdown 正文或 JSON 结构化二选一）
     */
    record PlanPreparation(String city, int days, String weatherSummary, List<String> tips,
                           RuleEngineService.PlanContext context, String message, String prompt) {
    }
}
