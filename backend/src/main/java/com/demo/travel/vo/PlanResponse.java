package com.demo.travel.vo;

import java.util.List;

/**
 * 旅行规划响应。
 *
 * @param conversationId 会话 ID（落库后回填）
 * @param city           城市
 * @param days           游玩天数
 * @param weatherSummary 天气摘要
 * @param dailyPlans     每日行程
 * @param tips           注意事项（规则引擎生成，模型增删无效）
 * @param rawText        自然语言行程文本
 */
public record PlanResponse(Long conversationId, String city, Integer days, String weatherSummary,
                           List<DailyPlan> dailyPlans, List<String> tips, String rawText) {
}
