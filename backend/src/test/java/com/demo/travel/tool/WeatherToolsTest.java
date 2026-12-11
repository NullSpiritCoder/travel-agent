package com.demo.travel.tool;

import com.demo.travel.provider.WeatherProvider;
import com.demo.travel.provider.WeatherUnavailableException;
import com.demo.travel.provider.model.DailyWeather;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * WeatherTools 单元测试：mock Provider，覆盖正常返回、空结果提示与服务不可用降级。
 */
@ExtendWith(MockitoExtension.class)
class WeatherToolsTest {

    /** mock 天气提供者。 */
    @Mock
    private WeatherProvider weatherProvider;

    /** 被测工具。 */
    private WeatherTools weatherTools;

    /**
     * 构建被测工具。
     */
    @BeforeEach
    void setUp() {
        weatherTools = new WeatherTools(weatherProvider);
    }

    /**
     * 有预报数据时原样返回，不附加提示。
     */
    @Test
    void returnsForecastWithoutNote() {
        when(weatherProvider.getDailyForecast("北京", 3)).thenReturn(List.of(
                new DailyWeather("2026-12-07", "7", "-3", "晴", "晴间多云", "nw", "3", "40%")));

        WeatherTools.WeatherToolResult result = weatherTools.getWeatherForecast("北京", 3);

        assertEquals("北京", result.city());
        assertEquals(3, result.days());
        assertEquals(1, result.forecast().size());
        assertNull(result.note());
    }

    /**
     * 预报为空时附加“未查询到天气数据”提示。
     */
    @Test
    void emptyForecastAddsNote() {
        when(weatherProvider.getDailyForecast("火星", 3)).thenReturn(List.of());

        WeatherTools.WeatherToolResult result = weatherTools.getWeatherForecast("火星", 3);

        assertTrue(result.forecast().isEmpty());
        assertTrue(result.note().contains("未查询到天气数据"));
    }

    /**
     * 天气服务不可用时降级为空预报并附加提示，不向上抛异常。
     */
    @Test
    void unavailableServiceDegradesWithNote() {
        when(weatherProvider.getDailyForecast("北京", 3))
                .thenThrow(new WeatherUnavailableException("mock 失败", null));

        WeatherTools.WeatherToolResult result = weatherTools.getWeatherForecast("北京", 3);

        assertTrue(result.forecast().isEmpty());
        assertTrue(result.note().contains("天气服务暂时不可用"));
    }
}
