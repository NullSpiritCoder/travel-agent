package com.demo.travel.service;

import com.demo.travel.provider.model.Attraction;
import com.demo.travel.provider.model.DailyWeather;
import com.demo.travel.vo.PlanResponse;

import java.util.List;

/**
 * 规则引擎：负责 tips 生成与模型输出的硬约束校验/兜底纠正（LLM 不参与判断）。
 */
public interface RuleEngineService {

    /**
     * 生成注意事项（命中规则去重后按固定顺序输出）。
     *
     * @param context 规划上下文
     * @return tips 列表
     */
    List<String> generateTips(PlanContext context);

    /**
     * 校验模型输出是否违反硬约束 R1–R2（R3 为注释规则，不在此校验）。
     *
     * @param plan    模型输出的方案（可为 null）
     * @param context 规划上下文
     * @return 违反项描述；为空表示通过
     */
    List<String> validate(PlanResponse plan, PlanContext context);

    /**
     * 校验通过后的规整：景点替换为候选列表中的权威数据，降水日安排室外景点时补“改选室内备选”提示（含室内候选清单）。
     *
     * @param plan    模型输出方案
     * @param context 规划上下文
     * @return 规整后的方案
     */
    PlanResponse normalize(PlanResponse plan, PlanContext context);

    /**
     * 兜底纠正：重试后仍违反约束时，由 Java 确定性重建每日行程。
     *
     * @param plan    最后一次模型输出（可为 null）
     * @param context 规划上下文
     * @return 满足 R1–R2 的方案（雨天室外安排附带室内备选提示；routeNote/rawText 由 Java 生成）
     */
    PlanResponse correct(PlanResponse plan, PlanContext context);

    /**
     * 规划上下文（Java 打包给规则引擎与模型的事实）。
     *
     * @param city          城市名称
     * @param days          游玩天数（1–7）
     * @param candidates    候选景点
     * @param userSpecified 用户点名的景点名称（已与候选匹配）
     * @param forecast      每日预报；用户已提供天气文本时为空
     * @param weatherText   用户提供的天气文本；未提供时为空串
     */
    record PlanContext(String city, int days, List<Attraction> candidates, List<String> userSpecified,
                       List<DailyWeather> forecast, String weatherText) {
    }
}
