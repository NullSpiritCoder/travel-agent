package com.demo.travel.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 和风天气配置。
 *
 * @param host      和风天气 API Host
 * @param key       API Key（请求头 X-QW-Api-Key），由环境变量 QWEATHER_KEY 注入
 * @param timeoutMs 单次请求超时时间（毫秒）
 */
@ConfigurationProperties(prefix = "weather.qweather")
public record WeatherProperties(String host, String key, int timeoutMs) {
}
