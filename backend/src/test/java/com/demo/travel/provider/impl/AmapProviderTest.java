package com.demo.travel.provider.impl;

import com.demo.travel.provider.model.Attraction;
import com.demo.travel.provider.model.WalkingLevel;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AmapProvider 单元测试：骨架降级 + 高德返回解析（不发起网络请求）。
 */
class AmapProviderTest {

    /** 未注入配置的 Provider（mcp-url 为空 → 骨架降级）。 */
    private final AmapProvider provider = new AmapProvider();

    /**
     * MCP 未配置时，北京返回骨架 5 个景点，名称唯一、字段完整，且带室外/步行强度标签。
     */
    @Test
    void returnsFiveSkeletonBeijingAttractionsWhenMcpNotConfigured() {
        List<Attraction> attractions = provider.listByCity("北京");

        assertEquals(5, attractions.size());
        assertEquals(5, attractions.stream().map(Attraction::name).distinct().count());
        assertTrue(attractions.stream().anyMatch(a -> "故宫博物院".equals(a.name())));
        assertTrue(attractions.stream().anyMatch(a -> a.type().contains("山")));
        assertTrue(attractions.stream()
                .allMatch(a -> !a.name().isBlank() && !a.type().isBlank() && !a.address().isBlank()));
        assertTrue(attractions.stream().allMatch(Attraction::outdoor));
        assertEquals(2, attractions.stream()
                .filter(a -> a.walkingLevel() == WalkingLevel.HIGH).count());
    }

    /**
     * MCP 未配置时，非北京城市返回空列表。
     */
    @Test
    void unknownCityReturnsEmptyListWhenMcpNotConfigured() {
        assertTrue(provider.listByCity("上海").isEmpty());
    }

    /**
     * 地址存在但 key 为空时视为未配置，直接骨架降级（不发起网络请求）。
     */
    @Test
    void emptyKeyTreatedAsNotConfigured() {
        AmapProvider unconfigured = new AmapProvider();
        ReflectionTestUtils.setField(unconfigured, "mcpUrl", "https://mcp.amap.com/mcp?key=");

        assertEquals(5, unconfigured.listByCity("北京").size());
        assertTrue(unconfigured.listByCity("上海").isEmpty());
    }

    /**
     * 解析高德返回：字段映射（类型/室外/步行强度）、名称去重。
     */
    @Test
    void parsesPoisWithTypeOutdoorAndWalkingLevel() {
        String text = """
                {"suggestion":{"keywords":["景点"],"ciytes":[]},"pois":[
                  {"name":"故宫博物院","address":"北京市东城区景山前街4号","typecode":"110202"},
                  {"name":"中国国家博物馆","address":"北京市东城区东长安街16号","typecode":"140100"},
                  {"name":"香山公园","address":"北京市海淀区买卖街40号","typecode":"110101"},
                  {"name":"故宫博物院","address":"重复项","typecode":"110202"}
                ]}
                """;

        List<Attraction> attractions = AmapProvider.parsePois(text);

        assertNotNull(attractions);
        assertEquals(3, attractions.size());

        Attraction forbiddenCity = attractions.get(0);
        assertEquals("故宫博物院", forbiddenCity.name());
        assertEquals("风景名胜", forbiddenCity.type());
        assertTrue(forbiddenCity.outdoor());
        assertEquals(WalkingLevel.MEDIUM, forbiddenCity.walkingLevel());

        Attraction museum = attractions.get(1);
        assertEquals("博物馆", museum.type());
        assertFalse(museum.outdoor());
        assertEquals(WalkingLevel.LOW, museum.walkingLevel());

        Attraction xiangshan = attractions.get(2);
        assertEquals("公园广场", xiangshan.type());
        assertEquals(WalkingLevel.HIGH, xiangshan.walkingLevel());
    }

    /**
     * 非 JSON 或缺少 pois 字段视为调用失败，返回 null。
     */
    @Test
    void invalidContentReturnsNull() {
        assertNull(AmapProvider.parsePois(null));
        assertNull(AmapProvider.parsePois("  "));
        assertNull(AmapProvider.parsePois("查询失败，请稍后重试"));
        assertNull(AmapProvider.parsePois("{\"success\":false}"));
    }

    /**
     * 合法 JSON 但 pois 为空返回空列表（不回退骨架）。
     */
    @Test
    void emptyPoisReturnsEmptyList() {
        List<Attraction> attractions = AmapProvider.parsePois("{\"pois\":[]}");

        assertNotNull(attractions);
        assertTrue(attractions.isEmpty());
    }

    /**
     * 结果按名称去重后最多保留 20 个。
     */
    @Test
    void capsAttractionsAtTwenty() {
        StringBuilder pois = new StringBuilder();
        for (int i = 1; i <= 22; i++) {
            if (i > 1) {
                pois.append(',');
            }
            pois.append("{\"name\":\"景点").append(i)
                    .append("\",\"address\":\"地址").append(i)
                    .append("\",\"typecode\":\"110202\"}");
        }

        List<Attraction> attractions = AmapProvider.parsePois("{\"pois\":[" + pois + "]}");

        assertEquals(20, attractions.size());
    }

    /**
     * 日志地址脱敏：隐藏 key 参数。
     */
    @Test
    void masksKeyInLoggedUrl() {
        assertEquals("https://mcp.amap.com/mcp?key=***",
                AmapProvider.maskKey("https://mcp.amap.com/mcp?key=secret123"));
        assertEquals("https://mcp.amap.com/mcp?key=***&x=1",
                AmapProvider.maskKey("https://mcp.amap.com/mcp?key=secret123&x=1"));
        assertNull(AmapProvider.maskKey(null));
    }
}
