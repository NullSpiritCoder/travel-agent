package com.demo.travel.provider.model;

/**
 * 单日天气（字段取自和风 /weather/v1/daily 的 days 元素）。
 *
 * @param date         日期（yyyy-MM-dd，取自 forecastStartTime）
 * @param tempMax      最高气温（℃，四舍五入取整）
 * @param tempMin      最低气温（℃，四舍五入取整）
 * @param textDay      白天天气现象（daytime.condition.text）
 * @param textNight    夜间天气现象（nighttime.condition.text）
 * @param windDirDay   白天风向方位代码（如 nw）
 * @param windScaleDay 白天蒲福风级（daytime.wind.scale）
 * @param humidity     白天平均相对湿度百分比（如 52%）
 */
public record DailyWeather(String date, String tempMax, String tempMin, String textDay, String textNight,
                           String windDirDay, String windScaleDay, String humidity) {
}
