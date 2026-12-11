package com.demo.travel.service.impl;

import com.demo.travel.provider.model.Attraction;
import com.demo.travel.provider.model.DailyWeather;
import com.demo.travel.service.RuleEngineService;
import com.demo.travel.vo.DailyPlan;
import com.demo.travel.vo.PlanResponse;
import com.demo.travel.vo.PlannedAttraction;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 规则引擎实现：tips 生成 + 硬约束校验（R1–R2）+ 雨天室内备选注释（R3）+ 规整与兜底纠正，全部由 Java 判断，LLM 只负责语言组织。
 */
@Slf4j
@Service
public class RuleEngineServiceImpl implements RuleEngineService {

    /** 每日景点数上限（R2）。 */
    private static final int MAX_ATTRACTIONS_PER_DAY = 2;

    /** 触发“轻便背包”等长线提示的天数阈值。 */
    private static final int LONG_TRIP_DAYS = 5;

    /** 高温阈值（℃），命中防晒规则。 */
    private static final double HOT_TEMPERATURE = 35.0;

    /** 降水关键词。 */
    private static final String[] RAIN_WORDS = {"雨", "雪"};

    /** 晴热关键词。 */
    private static final String[] SUNNY_WORDS = {"晴", "高温", "炎热"};

    /** 低温大风关键词。 */
    private static final String[] COLD_WORDS = {"降温", "大风", "低温"};

    /** 山岳类关键词。 */
    private static final String[] MOUNTAIN_WORDS = {"山", "登山", "徒步", "索道"};

    /** 海滨类关键词。 */
    private static final String[] SEASIDE_WORDS = {"海滨", "海滩", "海岛", "沿海"};

    /** 降水日安排室外景点且无室内候选时的提示语。 */
    private static final String INDOOR_HINT = "（雨天建议改选室内备选场馆）";

    /** 降水日安排室外景点且存在室内候选时的提示模板（参数：室内景点清单）。 */
    private static final String INDOOR_HINT_WITH_LIST = "（雨天建议改选室内备选：%s）";

    /** routeNote 中判断是否已含室内提示的关键词。 */
    private static final String INDOOR_KEYWORD = "室内";

    /** 空日期的占位说明。 */
    private static final String EMPTY_DAY_NOTE = "自由活动（候选景点不足）";

    /**
     * 生成注意事项：按规则表命中并去重，保持固定顺序。
     *
     * @param context 规划上下文
     * @return tips 列表
     */
    @Override
    public List<String> generateTips(PlanContext context) {
        StringBuilder weather = new StringBuilder(context.weatherText() == null ? "" : context.weatherText());
        boolean hotDay = false;
        for (DailyWeather day : context.forecast()) {
            weather.append(' ').append(day.textDay()).append(' ').append(day.textNight());
            double tempMax = parseDouble(day.tempMax());
            if (!Double.isNaN(tempMax) && tempMax >= HOT_TEMPERATURE) {
                hotDay = true;
            }
        }
        String weatherText = weather.toString();
        boolean mountain = context.candidates().stream()
                .anyMatch(attraction -> containsAny(attraction.type(), MOUNTAIN_WORDS)
                        || containsAny(attraction.name(), MOUNTAIN_WORDS));
        boolean seaside = context.candidates().stream()
                .anyMatch(attraction -> containsAny(attraction.type(), SEASIDE_WORDS)
                        || containsAny(attraction.name(), SEASIDE_WORDS));

        LinkedHashSet<String> tips = new LinkedHashSet<>();
        if (containsAny(weatherText, RAIN_WORDS)) {
            tips.add("雨伞");
            tips.add("雨衣");
            tips.add("防水鞋套");
        }
        if (containsAny(weatherText, SUNNY_WORDS) || hotDay) {
            tips.add("防晒霜");
            tips.add("遮阳伞");
            tips.add("墨镜");
            tips.add("帽子");
        }
        if (mountain) {
            tips.add("登山杖");
            tips.add("能量胶");
            tips.add("防滑鞋");
        }
        if (seaside) {
            tips.add("遮阳伞");
            tips.add("防晒霜");
            tips.add("拖鞋");
            tips.add("防水袋");
        }
        if (containsAny(weatherText, COLD_WORDS)) {
            tips.add("保暖外套");
            tips.add("防风衣");
        }
        if (context.days() >= LONG_TRIP_DAYS || mountain) {
            tips.add("轻便背包");
            tips.add("水壶");
            tips.add("常用药品");
        }
        return List.copyOf(tips);
    }

    /**
     * 校验模型输出是否违反硬约束 R1–R2（R3 为注释规则，不判违规）。
     *
     * @param plan    模型输出的方案（可为 null）
     * @param context 规划上下文
     * @return 违反项描述；为空表示通过
     */
    @Override
    public List<String> validate(PlanResponse plan, PlanContext context) {
        List<String> violations = new ArrayList<>();
        List<DailyPlan> dailyPlans = plan == null ? null : plan.dailyPlans();
        if (dailyPlans == null || dailyPlans.isEmpty()) {
            violations.add("R1 方案缺少每日行程");
            return violations;
        }
        if (dailyPlans.size() != context.days()) {
            violations.add("R1 天数不一致：方案 " + dailyPlans.size() + " 天，应为 " + context.days() + " 天");
        }
        Map<String, Attraction> candidateMap = candidateMap(context);
        Set<String> plannedNames = new LinkedHashSet<>();
        for (int i = 0; i < dailyPlans.size(); i++) {
            DailyPlan day = dailyPlans.get(i);
            if (day == null) {
                violations.add("R1 第 " + (i + 1) + " 天数据缺失");
                continue;
            }
            if (day.day() == null || day.day() != i + 1) {
                violations.add("R1 第 " + (i + 1) + " 天编号应为 " + (i + 1));
            }
            List<PlannedAttraction> attractions = day.attractions() == null ? List.of() : day.attractions();
            if (attractions.size() > MAX_ATTRACTIONS_PER_DAY) {
                violations.add("R2 第 " + (i + 1) + " 天安排了 " + attractions.size()
                        + " 个景点，最多 " + MAX_ATTRACTIONS_PER_DAY + " 个");
            }
            if (attractions.isEmpty() && context.candidates().size() >= context.days()) {
                violations.add("R2 第 " + (i + 1) + " 天没有安排景点");
            }
            for (PlannedAttraction planned : attractions) {
                String name = planned == null ? null : planned.name();
                if (name == null || !candidateMap.containsKey(name)) {
                    violations.add("R1 景点“" + name + "”不在候选列表");
                } else if (!plannedNames.add(name)) {
                    violations.add("R1 景点“" + name + "”重复安排");
                }
            }
        }
        for (String specified : context.userSpecified()) {
            if (!plannedNames.contains(specified)) {
                violations.add("R1 缺少用户点名景点“" + specified + "”");
            }
        }
        return violations;
    }

    /**
     * 校验通过后的规整：景点替换为候选列表中的权威数据，降水日安排室外景点时补“改选室内备选”提示。
     *
     * @param plan    模型输出方案
     * @param context 规划上下文
     * @return 规整后的方案
     */
    @Override
    public PlanResponse normalize(PlanResponse plan, PlanContext context) {
        if (plan == null || plan.dailyPlans() == null) {
            return correct(plan, context);
        }
        Map<String, Attraction> candidateMap = candidateMap(context);
        Set<Integer> rainyDays = rainyDayIndexes(context);
        List<DailyPlan> normalized = new ArrayList<>();
        for (int i = 0; i < plan.dailyPlans().size(); i++) {
            DailyPlan day = plan.dailyPlans().get(i);
            List<PlannedAttraction> attractions = new ArrayList<>();
            if (day != null && day.attractions() != null) {
                for (PlannedAttraction planned : day.attractions()) {
                    Attraction candidate = planned == null ? null : candidateMap.get(planned.name());
                    attractions.add(candidate == null ? planned
                            : new PlannedAttraction(candidate.name(), candidate.type(), candidate.address()));
                }
            }
            String routeNote = day == null ? null : day.routeNote();
            if (rainyDays.contains(i + 1) && hasOutdoor(attractions, candidateMap)
                    && (routeNote == null || !routeNote.contains(INDOOR_KEYWORD))) {
                Set<String> dayNames = new HashSet<>();
                attractions.forEach(planned -> {
                    if (planned != null && planned.name() != null) {
                        dayNames.add(planned.name());
                    }
                });
                routeNote = (routeNote == null ? "" : routeNote) + indoorHint(context, dayNames);
            }
            normalized.add(new DailyPlan(i + 1, attractions, routeNote));
        }
        return new PlanResponse(plan.conversationId(), plan.city(), plan.days(), plan.weatherSummary(),
                normalized, plan.tips(), plan.rawText());
    }

    /**
     * 兜底纠正：按候选列表确定性重建每日行程，保证满足 R1–R2，雨天室外安排补室内备选提示。
     *
     * @param plan    最后一次模型输出（可为 null）
     * @param context 规划上下文
     * @return 满足约束的方案
     */
    @Override
    public PlanResponse correct(PlanResponse plan, PlanContext context) {
        int days = context.days();
        List<Attraction> pool = new ArrayList<>(context.candidates());
        List<List<Attraction>> buckets = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            buckets.add(new ArrayList<>());
        }
        int index = 0;
        for (int d = 0; d < days && index < pool.size(); d++) {
            buckets.get(d).add(pool.get(index++));
        }
        for (int d = 0; d < days && index < pool.size(); d++) {
            if (buckets.get(d).size() < MAX_ATTRACTIONS_PER_DAY) {
                buckets.get(d).add(pool.get(index++));
            }
        }
        Set<Integer> rainyDays = rainyDayIndexes(context);
        List<DailyPlan> dailyPlans = new ArrayList<>();
        for (int d = 0; d < days; d++) {
            List<Attraction> bucket = buckets.get(d);
            List<PlannedAttraction> attractions = bucket.stream()
                    .map(attraction -> new PlannedAttraction(attraction.name(), attraction.type(),
                            attraction.address()))
                    .toList();
            String routeNote = buildRouteNote(bucket, rainyDays.contains(d + 1), context);
            dailyPlans.add(new DailyPlan(d + 1, attractions, routeNote));
        }
        String rawText = plan != null && plan.rawText() != null && !plan.rawText().isBlank()
                ? plan.rawText() : buildRawText(context, dailyPlans);
        return new PlanResponse(plan == null ? null : plan.conversationId(), context.city(), days,
                plan == null ? null : plan.weatherSummary(), dailyPlans,
                plan == null ? List.of() : plan.tips(), rawText);
    }

    /**
     * 判断一天是否安排了室外景点（以候选权威数据为准）。
     *
     * @param attractions  当天方案景点
     * @param candidateMap 候选景点映射
     * @return true 表示当天存在室外景点
     */
    private boolean hasOutdoor(List<PlannedAttraction> attractions, Map<String, Attraction> candidateMap) {
        return attractions.stream()
                .map(planned -> planned == null ? null : candidateMap.get(planned.name()))
                .anyMatch(attraction -> attraction != null && attraction.outdoor());
    }

    /**
     * 构建雨天室内备选提示：列出候选中的室内景点（排除当天已排），无室内候选时给通用提示。
     *
     * @param context  规划上下文
     * @param dayNames 当天已排景点名称
     * @return 提示文案
     */
    private String indoorHint(PlanContext context, Set<String> dayNames) {
        List<String> alternatives = context.candidates().stream()
                .filter(attraction -> !attraction.outdoor() && !dayNames.contains(attraction.name()))
                .map(Attraction::name)
                .toList();
        return alternatives.isEmpty()
                ? INDOOR_HINT
                : String.format(INDOOR_HINT_WITH_LIST, String.join("、", alternatives));
    }

    /**
     * 生成单日路线说明，降水日安排室外景点时追加室内备选提示。
     *
     * @param bucket   当天景点
     * @param rainyDay 是否降水日
     * @param context  规划上下文
     * @return 路线说明
     */
    private String buildRouteNote(List<Attraction> bucket, boolean rainyDay, PlanContext context) {
        String note;
        if (bucket.isEmpty()) {
            note = EMPTY_DAY_NOTE;
        } else if (bucket.size() == 1) {
            note = "全天：" + bucket.getFirst().name();
        } else {
            note = "上午：" + bucket.get(0).name() + "；下午：" + bucket.get(1).name();
        }
        if (rainyDay && bucket.stream().anyMatch(Attraction::outdoor)) {
            Set<String> dayNames = new HashSet<>();
            bucket.forEach(attraction -> dayNames.add(attraction.name()));
            note = note + indoorHint(context, dayNames);
        }
        return note;
    }

    /**
     * 兜底生成自然语言行程文本。
     *
     * @param context    规划上下文
     * @param dailyPlans 每日行程
     * @return 行程文本
     */
    private String buildRawText(PlanContext context, List<DailyPlan> dailyPlans) {
        StringBuilder text = new StringBuilder();
        text.append("## ").append(context.city()).append(' ').append(context.days()).append(" 日游行程\n");
        for (DailyPlan day : dailyPlans) {
            text.append("\n第 ").append(day.day()).append(" 天：").append(day.routeNote()).append('\n');
        }
        return text.toString();
    }

    /**
     * 计算降水日集合（1 开始）：有预报按预报每天判断；无预报但用户天气文本含雨雪时视为每天降水。
     *
     * @param context 规划上下文
     * @return 降水日集合
     */
    private Set<Integer> rainyDayIndexes(PlanContext context) {
        Set<Integer> rainyDays = new HashSet<>();
        List<DailyWeather> forecast = context.forecast();
        if (forecast != null && !forecast.isEmpty()) {
            for (int i = 0; i < forecast.size(); i++) {
                DailyWeather day = forecast.get(i);
                String text = (day.textDay() == null ? "" : day.textDay())
                        + " " + (day.textNight() == null ? "" : day.textNight());
                if (containsAny(text, RAIN_WORDS)) {
                    rainyDays.add(i + 1);
                }
            }
            return rainyDays;
        }
        if (containsAny(context.weatherText(), RAIN_WORDS)) {
            for (int d = 1; d <= context.days(); d++) {
                rainyDays.add(d);
            }
        }
        return rainyDays;
    }

    /**
     * 构建候选景点的名称索引。
     *
     * @param context 规划上下文
     * @return name → 景点
     */
    private Map<String, Attraction> candidateMap(PlanContext context) {
        Map<String, Attraction> map = new LinkedHashMap<>();
        for (Attraction attraction : context.candidates()) {
            map.putIfAbsent(attraction.name(), attraction);
        }
        return map;
    }

    /**
     * 判断文本是否包含任一关键词。
     *
     * @param text     文本
     * @param keywords 关键词
     * @return 是否命中
     */
    private boolean containsAny(String text, String[] keywords) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 解析数字字符串，失败返回 NaN。
     *
     * @param value 数字字符串
     * @return 数值或 NaN
     */
    private double parseDouble(String value) {
        try {
            return value == null ? Double.NaN : Double.parseDouble(value);
        } catch (NumberFormatException e) {
            log.debug("温度解析失败: {}", value);
            return Double.NaN;
        }
    }
}
