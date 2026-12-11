package com.demo.travel.provider.impl;

import com.demo.travel.config.WeatherProperties;
import com.demo.travel.provider.WeatherProvider;
import com.demo.travel.provider.WeatherUnavailableException;
import com.demo.travel.provider.model.CityInfo;
import com.demo.travel.provider.model.DailyWeather;
import tools.jackson.databind.JsonNode;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 和风天气数据提供者实现：启动时缓存热门城市，未命中时按需调用城市搜索解析全国城市，按经纬度查询每日预报。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class QWeatherProvider implements WeatherProvider {

    /** API Key 请求头名称。 */
    private static final String API_KEY_HEADER = "X-QW-Api-Key";

    /** 最大尝试次数（失败自动重试 1 次）。 */
    private static final int MAX_ATTEMPTS = 2;

    /** 接口语言。 */
    private static final String LANG = "zh";

    /** 城市缓存容量上限（热门城市 + 按需解析）；超出后新城市不再缓存，但仍可实时解析查询。 */
    private static final int MAX_CACHED_CITIES = 200;

    /** 和风天气 RestClient。 */
    private final RestClient qweatherRestClient;

    /** 和风天气配置。 */
    private final WeatherProperties properties;

    /** 城市缓存，key 为城市名称；启动预热热门城市，未命中时按需解析写入。 */
    private final Map<String, CityInfo> cityCache = new ConcurrentHashMap<>();

    /**
     * 启动时加载热门城市缓存；未配置 Key 或加载失败均不阻塞启动（天气服务降级）。
     */
    @PostConstruct
    void init() {
        if (!StringUtils.hasText(properties.key())) {
            log.warn("QWEATHER_KEY 未配置，跳过热门城市缓存加载，天气服务降级");
            return;
        }
        try {
            loadCityCache();
        } catch (Exception e) {
            log.warn("热门城市缓存加载失败，天气服务降级: {}", e.getMessage());
        }
    }

    /**
     * 调用热门城市接口并刷新内存缓存（key=城市 name，经纬度保留 2 位小数）。
     */
    public void loadCityCache() {
        JsonNode root = requestWithRetry(
                () -> qweatherRestClient.get()
                        .uri("/geo/v2/city/top")
                        .header(API_KEY_HEADER, properties.key())
                        .retrieve()
                        .body(JsonNode.class),
                "热门城市接口");
        Map<String, CityInfo> cache = new HashMap<>();
        JsonNode cities = root == null ? null : root.path("topCityList");
        if (cities != null && cities.isArray()) {
            for (JsonNode node : cities) {
                CityInfo city = new CityInfo(
                        node.path("name").asString(),
                        round2(node.path("lat").asString()),
                        round2(node.path("lon").asString()),
                        node.path("adm2").asString(),
                        node.path("adm1").asString(),
                        node.path("country").asString());
                if (StringUtils.hasText(city.name())) {
                    cache.put(city.name(), city);
                }
            }
        }
        cityCache.clear();
        cityCache.putAll(cache);
        log.info("热门城市缓存加载完成，共 {} 个城市", cityCache.size());
    }

    @Override
    public Set<String> supportedCities() {
        return Set.copyOf(cityCache.keySet());
    }

    @Override
    public Optional<CityInfo> findCity(String cityName) {
        if (!StringUtils.hasText(cityName)) {
            return Optional.empty();
        }
        CityInfo cached = cityCache.get(cityName);
        if (cached != null) {
            return Optional.of(cached);
        }
        if (!StringUtils.hasText(properties.key())) {
            return Optional.empty();
        }
        Optional<CityInfo> resolved = lookupCity(cityName);
        resolved.ifPresent(city -> cacheCity(cityName, city));
        return resolved;
    }

    @Override
    public List<DailyWeather> getDailyForecast(String cityName, int days) {
        CityInfo city = findCity(cityName).orElse(null);
        if (city == null) {
            log.warn("城市无法解析，city={}", cityName);
            return List.of();
        }
        JsonNode root = requestWithRetry(
                () -> qweatherRestClient.get()
                        .uri(uriBuilder -> uriBuilder.path("/weather/v1/daily/{lat}/{lon}")
                                .queryParam("days", days)
                                .queryParam("localTime", true)
                                .queryParam("lang", LANG)
                                .build(city.lat(), city.lon()))
                        .header(API_KEY_HEADER, properties.key())
                        .retrieve()
                        .body(JsonNode.class),
                "天气日报接口");
        List<DailyWeather> forecast = new ArrayList<>();
        JsonNode dayNodes = root == null ? null : root.path("days");
        if (dayNodes != null && dayNodes.isArray()) {
            for (JsonNode node : dayNodes) {
                JsonNode daytime = node.path("daytime");
                JsonNode nighttime = node.path("nighttime");
                forecast.add(new DailyWeather(
                        dateOf(node.path("forecastStartTime").asString()),
                        round0(node.path("temperatureMax").path("value")),
                        round0(node.path("temperatureMin").path("value")),
                        daytime.path("condition").path("text").asString(),
                        nighttime.path("condition").path("text").asString(),
                        daytime.path("wind").path("direction").path("compass").asString(),
                        daytime.path("wind").path("scale").asString(),
                        percentOf(daytime.path("humidity"))));
            }
        }
        log.debug("天气日报查询完成，city={}, days={}, 返回 {} 天", cityName, days, forecast.size());
        return List.copyOf(forecast);
    }

    /**
     * 调用城市搜索接口按名称解析城市（全国城市），解析不到返回空。
     *
     * @param cityName 城市名称
     * @return 城市信息；接口返回空结果时返回 {@link Optional#empty()}
     */
    private Optional<CityInfo> lookupCity(String cityName) {
        JsonNode root = requestWithRetry(
                () -> qweatherRestClient.get()
                        .uri(uriBuilder -> uriBuilder.path("/geo/v2/city/lookup")
                                .queryParam("location", cityName)
                                .queryParam("number", 1)
                                .queryParam("lang", LANG)
                                .build())
                        .header(API_KEY_HEADER, properties.key())
                        .retrieve()
                        .body(JsonNode.class),
                "城市搜索接口");
        JsonNode locations = root == null ? null : root.path("location");
        if (locations == null || !locations.isArray() || locations.isEmpty()) {
            log.warn("城市搜索未命中，city={}", cityName);
            return Optional.empty();
        }
        JsonNode node = locations.get(0);
        CityInfo city = new CityInfo(
                node.path("name").asString(),
                round2(node.path("lat").asString()),
                round2(node.path("lon").asString()),
                node.path("adm2").asString(),
                node.path("adm1").asString(),
                node.path("country").asString());
        log.debug("城市搜索命中，入参={}, 解析名称={}, lat={}, lon={}",
                cityName, city.name(), city.lat(), city.lon());
        return Optional.of(city);
    }

    /**
     * 写入城市缓存（输入名与解析名双 key），达到容量上限后不再新增。
     *
     * @param queryName 用户输入的城市名称
     * @param city      解析出的城市信息
     */
    private void cacheCity(String queryName, CityInfo city) {
        if (cityCache.size() >= MAX_CACHED_CITIES) {
            log.warn("城市缓存已达上限 {}，本次不缓存: {}", MAX_CACHED_CITIES, queryName);
            return;
        }
        cityCache.put(queryName, city);
        if (StringUtils.hasText(city.name())) {
            cityCache.put(city.name(), city);
        }
    }

    /**
     * 执行请求；失败自动重试 1 次，仍失败抛 {@link WeatherUnavailableException}。
     *
     * @param request 请求调用
     * @param apiName 接口名称（用于日志）
     * @return 响应 JSON
     */
    private JsonNode requestWithRetry(Supplier<JsonNode> request, String apiName) {
        RestClientException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                JsonNode body = request.get();
                log.debug("{} 调用成功（第 {}/{} 次）", apiName, attempt, MAX_ATTEMPTS);
                return body;
            } catch (RestClientException e) {
                last = e;
                log.warn("{} 调用失败（第 {}/{} 次）: {}", apiName, attempt, MAX_ATTEMPTS, e.getMessage());
            }
        }
        throw new WeatherUnavailableException(apiName + "重试后仍不可用", last);
    }

    /**
     * 将经纬度字符串格式化为 2 位小数。
     *
     * @param raw 原始值
     * @return 2 位小数字符串；非法数值原样返回
     */
    private String round2(String raw) {
        try {
            return String.format(Locale.ROOT, "%.2f", Double.parseDouble(raw));
        } catch (NumberFormatException e) {
            log.warn("经纬度格式非法: {}", raw);
            return raw;
        }
    }

    /**
     * 截取 ISO 时间字符串的日期部分（yyyy-MM-dd）。
     *
     * @param isoTime ISO 时间，如 2026-12-07T00:00+08:00
     * @return 日期字符串；空值或过短时原样返回
     */
    private String dateOf(String isoTime) {
        return isoTime != null && isoTime.length() >= 10 ? isoTime.substring(0, 10) : isoTime;
    }

    /**
     * 数值节点四舍五入取整为字符串。
     *
     * @param node 数值节点
     * @return 取整字符串；节点缺失返回空串
     */
    private String round0(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull()
                ? "" : String.valueOf(Math.round(node.asDouble()));
    }

    /**
     * 0~1 的比例节点转换为百分比字符串（如 0.52 → "52%"）。
     *
     * @param node 比例节点
     * @return 百分比字符串；节点缺失返回空串
     */
    private String percentOf(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull()
                ? "" : Math.round(node.asDouble() * 100) + "%";
    }
}
