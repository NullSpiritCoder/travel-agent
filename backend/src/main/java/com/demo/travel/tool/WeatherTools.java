package com.demo.travel.tool;

import com.demo.travel.provider.WeatherProvider;
import com.demo.travel.provider.WeatherUnavailableException;
import com.demo.travel.provider.model.DailyWeather;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 天气工具：供模型按需查询城市天气预报。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeatherTools {

    /** 天气数据提供者。 */
    private final WeatherProvider weatherProvider;

    /**
     * 查询城市未来数天的天气预报；服务不可用时返回降级提示。
     *
     * @param city 城市名称
     * @param days 预报天数
     * @return 工具结果（含降级提示）
     */
    @Tool(name = "getWeatherForecast",
            description = "查询城市未来几天的天气预报，支持全国城市（按城市名称自动解析）；用户消息中已提供天气文本时不要调用本工具")
    public WeatherToolResult getWeatherForecast(
            @ToolParam(description = "城市名称，例如：北京") String city,
            @ToolParam(description = "预报天数，1-10 的整数") int days) {
        log.info("tool.getWeatherForecast 入参: city={}, days={}", city, days);
        List<DailyWeather> forecast;
        String note = null;
        try {
            forecast = weatherProvider.getDailyForecast(city, days);
            if (forecast.isEmpty()) {
                note = "未查询到天气数据，请让用户提供天气文本或更换城市";
            }
        } catch (WeatherUnavailableException e) {
            forecast = List.of();
            note = "天气服务暂时不可用，请让用户提供天气文本";
            log.warn("tool.getWeatherForecast 降级: {}", e.getMessage());
        }
        WeatherToolResult result = new WeatherToolResult(city, days, forecast, note);
        log.info("tool.getWeatherForecast 出参: {}", result);
        return result;
    }

    /**
     * 天气工具返回结果。
     *
     * @param city     城市名称
     * @param days     请求天数
     * @param forecast 每日天气（可能为空）
     * @param note     附加提示（数据缺失或服务降级时非空）
     */
    public record WeatherToolResult(String city, int days, List<DailyWeather> forecast, String note) {
    }
}
