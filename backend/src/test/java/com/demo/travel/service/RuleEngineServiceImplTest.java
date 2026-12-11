package com.demo.travel.service;

import com.demo.travel.provider.model.Attraction;
import com.demo.travel.provider.model.DailyWeather;
import com.demo.travel.provider.model.WalkingLevel;
import com.demo.travel.service.impl.RuleEngineServiceImpl;
import com.demo.travel.vo.DailyPlan;
import com.demo.travel.vo.PlanResponse;
import com.demo.travel.vo.PlannedAttraction;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 规则引擎单元测试：tips 生成、硬约束校验（R1–R2）、雨天室内备选注释、规整与兜底纠正。
 */
class RuleEngineServiceImplTest {

    /** 被测规则引擎。 */
    private final RuleEngineServiceImpl ruleEngine = new RuleEngineServiceImpl();

    /** 故宫：室外、步行强度高。 */
    private static final Attraction GUGONG =
            new Attraction("故宫博物院", "历史古迹", "北京市东城区景山前街4号", true, WalkingLevel.HIGH);

    /** 天安门：室外、步行强度低。 */
    private static final Attraction TIANANMEN =
            new Attraction("天安门广场", "城市地标", "北京市东城区东长安街", true, WalkingLevel.LOW);

    /** 颐和园：室外、步行强度中。 */
    private static final Attraction YIHEYUAN =
            new Attraction("颐和园", "园林", "北京市海淀区新建宫门路19号", true, WalkingLevel.MEDIUM);

    /** 天坛：室外、步行强度中。 */
    private static final Attraction TIANTAN =
            new Attraction("天坛公园", "历史古迹", "北京市东城区天坛东里甲1号", true, WalkingLevel.MEDIUM);

    /** 香山：室外、步行强度高。 */
    private static final Attraction XIANGSHAN =
            new Attraction("香山公园", "山岳", "北京市海淀区买卖街40号", true, WalkingLevel.HIGH);

    /** 室内夹具（骨架无室内景点，仅单测使用）。 */
    private static final Attraction MUSEUM =
            new Attraction("国家博物馆", "博物馆", "北京市东城区东长安街16号", false, WalkingLevel.LOW);

    /** 海滨夹具（骨架无海滨场景，仅单测使用）。 */
    private static final Attraction BEACH =
            new Attraction("亚龙湾", "海滨", "三亚市吉阳区", true, WalkingLevel.MEDIUM);

    /** 北京骨架候选列表。 */
    private static final List<Attraction> BEIJING = List.of(GUGONG, TIANANMEN, YIHEYUAN, TIANTAN, XIANGSHAN);

    /**
     * 构建规划上下文。
     *
     * @param days       天数
     * @param candidates 候选景点
     * @param specified  用户点名景点
     * @param forecast   每日预报
     * @param weather    用户天气文本
     * @return 上下文
     */
    private static RuleEngineService.PlanContext context(int days, List<Attraction> candidates,
                                                         List<String> specified, List<DailyWeather> forecast,
                                                         String weather) {
        return new RuleEngineService.PlanContext("北京", days, candidates, specified, forecast, weather);
    }

    /**
     * 构建单日天气。
     *
     * @param date      日期
     * @param tempMax   最高温
     * @param tempMin   最低温
     * @param textDay   白天天气
     * @param textNight 夜间天气
     * @return 单日天气
     */
    private static DailyWeather day(String date, String tempMax, String tempMin, String textDay, String textNight) {
        return new DailyWeather(date, tempMax, tempMin, textDay, textNight, "nne", "2", "60%");
    }

    /**
     * 景点转方案条目。
     *
     * @param attraction 景点
     * @return 方案条目
     */
    private static PlannedAttraction pa(Attraction attraction) {
        return new PlannedAttraction(attraction.name(), attraction.type(), attraction.address());
    }

    /**
     * 构建单日行程。
     *
     * @param day         第几天
     * @param attractions 景点
     * @return 单日行程
     */
    private static DailyPlan dayPlan(int day, Attraction... attractions) {
        return new DailyPlan(day, Arrays.stream(attractions).map(RuleEngineServiceImplTest::pa).toList(), "上午/下午安排");
    }

    /**
     * 雨天 + 山岳候选：tips 含雨具与登山装备，不含防晒。
     */
    @Test
    void generateTipsMatchesRainAndMountainRules() {
        List<String> tips = ruleEngine.generateTips(context(3, BEIJING, List.of(), List.of(), "小雨"));

        assertTrue(tips.containsAll(List.of("雨伞", "雨衣", "防水鞋套")));
        assertTrue(tips.containsAll(List.of("登山杖", "能量胶", "防滑鞋")));
        assertTrue(tips.contains("轻便背包"));
        assertFalse(tips.contains("防晒霜"));
    }

    /**
     * 晴天 + 降温：防晒与保暖同时命中。
     */
    @Test
    void generateTipsMatchesSunnyAndColdRules() {
        List<String> tips = ruleEngine.generateTips(context(2, List.of(TIANANMEN), List.of(), List.of(), "晴，降温"));

        assertTrue(tips.containsAll(List.of("防晒霜", "遮阳伞", "墨镜", "帽子")));
        assertTrue(tips.containsAll(List.of("保暖外套", "防风衣")));
    }

    /**
     * 预报最高温 ≥35℃ 时即使天气文本无关键词也命中防晒。
     */
    @Test
    void generateTipsMatchesForecastHighTemperature() {
        List<DailyWeather> forecast = List.of(day("2026-12-07", "36", "26", "多云", "多云"));

        List<String> tips = ruleEngine.generateTips(context(1, List.of(TIANANMEN), List.of(), forecast, ""));

        assertTrue(tips.contains("防晒霜"));
    }

    /**
     * 海滨景点夹具命中海滨装备规则。
     */
    @Test
    void generateTipsMatchesSeasideRules() {
        List<String> tips = ruleEngine.generateTips(context(1, List.of(BEACH), List.of(), List.of(), ""));

        assertTrue(tips.containsAll(List.of("遮阳伞", "防晒霜", "拖鞋", "防水袋")));
    }

    /**
     * 多条规则命中同一物品时去重。
     */
    @Test
    void generateTipsDeduplicatesItems() {
        List<String> tips = ruleEngine.generateTips(context(1, List.of(BEACH), List.of(), List.of(), "晴"));

        assertEquals(1, tips.stream().filter("防晒霜"::equals).count());
    }

    /**
     * 合规方案（高强度景点在最暖日、无重复、每天 1–2 个）通过校验。
     */
    @Test
    void validatePassesCompliantPlan() {
        List<DailyWeather> forecast = List.of(
                day("2026-12-07", "2", "-2", "少云", "晴间多云"),
                day("2026-12-08", "0", "-4", "晴间多云", "晴间多云"),
                day("2026-12-09", "-2", "-6", "晴间多云", "晴间多云"));
        PlanResponse plan = new PlanResponse(null, "北京", 3, "", List.of(
                dayPlan(1, GUGONG, XIANGSHAN),
                dayPlan(2, TIANANMEN, YIHEYUAN),
                dayPlan(3, TIANTAN)), List.of(), "raw");

        assertTrue(ruleEngine.validate(plan, context(3, BEIJING, List.of(), forecast, "")).isEmpty());
    }

    /**
     * 天数不一致、每日超限、景点重复均被识别。
     */
    @Test
    void validateDetectsStructuralViolations() {
        PlanResponse plan = new PlanResponse(null, "北京", 2, "", List.of(
                new DailyPlan(1, List.of(pa(GUGONG), pa(GUGONG), pa(TIANANMEN)), "note"),
                new DailyPlan(2, List.of(pa(YIHEYUAN)), "note")), List.of(), "raw");

        List<String> violations = ruleEngine.validate(plan, context(3, BEIJING, List.of(), List.of(), ""));

        assertTrue(violations.stream().anyMatch(v -> v.contains("天数不一致")));
        assertTrue(violations.stream().anyMatch(v -> v.startsWith("R2") && v.contains("最多")));
        assertTrue(violations.stream().anyMatch(v -> v.contains("重复安排")));
    }

    /**
     * R3 为注释规则：降水日排室外且存在室内候选不再判违规。
     */
    @Test
    void validateAllowsOutdoorOnRainyDayWithIndoorCandidates() {
        List<Attraction> candidates = List.of(GUGONG, TIANANMEN, YIHEYUAN, TIANTAN, XIANGSHAN, MUSEUM);
        List<DailyWeather> forecast = List.of(
                day("2026-12-07", "0", "-3", "小雨", "多云"),
                day("2026-12-08", "0", "-4", "晴间多云", "晴间多云"));
        PlanResponse plan = new PlanResponse(null, "北京", 2, "", List.of(
                dayPlan(1, GUGONG),
                dayPlan(2, TIANANMEN)), List.of(), "raw");

        List<String> violations = ruleEngine.validate(plan, context(2, candidates, List.of(), forecast, ""));

        assertTrue(violations.isEmpty());
    }

    /**
     * 候选全部为室外时，降水日排室外不算违反 R3。
     */
    @Test
    void validateAllowsOutdoorWhenAllCandidatesOutdoor() {
        List<DailyWeather> forecast = List.of(
                day("2026-12-07", "1", "-3", "小雨", "多云"),
                day("2026-12-08", "0", "-4", "晴间多云", "晴间多云"));
        PlanResponse plan = new PlanResponse(null, "北京", 2, "", List.of(
                dayPlan(1, GUGONG),
                dayPlan(2, TIANANMEN, YIHEYUAN)), List.of(), "raw");

        assertTrue(ruleEngine.validate(plan, context(2, BEIJING, List.of(), forecast, "")).isEmpty());
    }

    /**
     * 兜底纠正重建出天数正确、无重复、每天 1–2 个景点的方案。
     */
    @Test
    void correctRebuildsValidPlan() {
        PlanResponse broken = new PlanResponse(null, "北京", 1, "", List.of(
                new DailyPlan(1, List.of(pa(GUGONG), pa(GUGONG), pa(TIANANMEN)), "note")), List.of(), "");

        PlanResponse corrected = ruleEngine.correct(broken, context(3, BEIJING, List.of(), List.of(), ""));

        assertEquals(3, corrected.dailyPlans().size());
        Set<String> names = new HashSet<>();
        for (DailyPlan day : corrected.dailyPlans()) {
            assertTrue(day.attractions().size() >= 1 && day.attractions().size() <= 2);
            for (PlannedAttraction attraction : day.attractions()) {
                assertTrue(names.add(attraction.name()));
                assertTrue(BEIJING.stream().anyMatch(c -> c.name().equals(attraction.name())));
            }
        }
        for (int i = 0; i < corrected.dailyPlans().size(); i++) {
            assertEquals(i + 1, corrected.dailyPlans().get(i).day().intValue());
        }
        assertNotNull(corrected.rawText());
        assertFalse(corrected.rawText().isBlank());
    }

    /**
     * 兜底纠正不再交换景点：保持确定性分配，降水日排室外时在 routeNote 列出室内备选。
     */
    @Test
    void correctKeepsArrangementAndAddsIndoorAlternatives() {
        List<Attraction> candidates = List.of(TIANANMEN, MUSEUM, YIHEYUAN);
        List<DailyWeather> forecast = List.of(
                day("2026-12-07", "0", "-3", "小雨", "小雨"),
                day("2026-12-08", "2", "-2", "晴间多云", "晴间多云"));

        PlanResponse corrected = ruleEngine.correct(null, context(2, candidates, List.of(), forecast, ""));

        List<String> rainyDayNames = corrected.dailyPlans().getFirst().attractions().stream()
                .map(PlannedAttraction::name).toList();
        assertFalse(rainyDayNames.contains("国家博物馆"));
        assertTrue(corrected.dailyPlans().getFirst().routeNote().contains("室内备选"));
        assertTrue(corrected.dailyPlans().getFirst().routeNote().contains("国家博物馆"));
    }

    /**
     * 规整会把景点替换为候选列表权威数据，并在降水日排室外时补室内备选清单。
     */
    @Test
    void normalizeReplacesAttractionDataAndAddsIndoorHint() {
        List<Attraction> candidates = List.of(GUGONG, TIANANMEN, YIHEYUAN, TIANTAN, XIANGSHAN, MUSEUM);
        PlanResponse plan = new PlanResponse(null, "北京", 1, "", List.of(
                new DailyPlan(1, List.of(new PlannedAttraction("故宫博物院", "历史古迹", "错误地址")),
                        "上午：故宫博物院")), List.of(), "raw");

        PlanResponse normalized = ruleEngine.normalize(plan, context(1, candidates, List.of(), List.of(), "小雨"));

        PlannedAttraction attraction = normalized.dailyPlans().getFirst().attractions().getFirst();
        assertEquals("北京市东城区景山前街4号", attraction.address());
        assertTrue(normalized.dailyPlans().getFirst().routeNote().contains("国家博物馆"));
    }

    /**
     * routeNote 已含室内提示时不重复追加。
     */
    @Test
    void normalizeKeepsExistingIndoorHint() {
        String note = "上午：故宫博物院（雨天建议改选室内备选：国家博物馆）";
        PlanResponse plan = new PlanResponse(null, "北京", 1, "", List.of(
                new DailyPlan(1, List.of(pa(GUGONG)), note)), List.of(), "raw");

        PlanResponse normalized = ruleEngine.normalize(plan, context(1, BEIJING, List.of(), List.of(), "小雨"));

        assertEquals(note, normalized.dailyPlans().getFirst().routeNote());
    }
}
