package com.demo.travel.provider;

import com.demo.travel.config.WeatherProperties;
import com.demo.travel.provider.impl.QWeatherProvider;
import com.demo.travel.provider.model.CityInfo;
import com.demo.travel.provider.model.DailyWeather;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * QWeatherProvider 单元测试：mock 和风接口，不依赖网络与 Key。
 */
class QWeatherProviderTest {

    /** mock 的热门城市接口地址。 */
    private static final String GEO_URL = "http://weather-mock/geo/v2/city/top";

    /** mock 的每日天气接口地址（纬度 39.90、经度 116.41，days=3）。 */
    private static final String DAILY_URL =
            "http://weather-mock/weather/v1/daily/39.90/116.41?days=3&localTime=true&lang=zh";

    /** mock 的城市搜索接口地址（广州）。 */
    private static final String LOOKUP_URL =
            "http://weather-mock/geo/v2/city/lookup?location=%E5%B9%BF%E5%B7%9E&number=1&lang=zh";

    /** mock 的城市搜索接口地址（洛阳市，用于别名双 key 缓存）。 */
    private static final String LOOKUP_URL_LUOYANG_CITY =
            "http://weather-mock/geo/v2/city/lookup?location=%E6%B4%9B%E9%98%B3%E5%B8%82&number=1&lang=zh";

    /** mock 的广州每日天气接口地址（纬度 23.13、经度 113.26，days=3）。 */
    private static final String DAILY_URL_GUANGZHOU =
            "http://weather-mock/weather/v1/daily/23.13/113.26?days=3&localTime=true&lang=zh";

    /** 热门城市 mock 响应。 */
    private static final String GEO_JSON = """
            {"code":"200","topCityList":[
              {"name":"北京","id":"101010100","lat":"39.9","lon":"116.4074","adm2":"北京","adm1":"北京市","country":"中国"},
              {"name":"上海","id":"101020100","lat":"31.23","lon":"121.47","adm2":"上海","adm1":"上海市","country":"中国"}
            ]}
            """;

    /** 城市搜索 mock 响应（广州）。 */
    private static final String LOOKUP_JSON = """
            {"code":"200","location":[
              {"name":"广州","id":"101280101","lat":"23.12518","lon":"113.26442","adm2":"广州","adm1":"广东省","country":"中国"}
            ]}
            """;

    /** 城市搜索无结果的 mock 响应。 */
    private static final String LOOKUP_EMPTY_JSON = """
            {"code":"200","location":[]}
            """;

    /** 城市搜索 mock 响应（入参“洛阳市”，解析名为“洛阳”）。 */
    private static final String LOOKUP_LUOYANG_CITY_JSON = """
            {"code":"200","location":[
              {"name":"洛阳","id":"101180901","lat":"34.61970","lon":"112.45390","adm2":"洛阳","adm1":"河南省","country":"中国"}
            ]}
            """;

    /** 每日天气 mock 响应（与和风 /weather/v1/daily 真实结构一致：days 数组 + 嵌套对象）。 */
    private static final String DAILY_JSON = """
            {"metadata":{"tag":"test"},"days":[
              {"forecastStartTime":"2026-12-07T00:00+08:00","forecastEndTime":"2026-12-08T00:00+08:00",
               "temperatureMax":{"value":6.6,"unit":"°C"},"temperatureMin":{"value":-2.9,"unit":"°C"},
               "uvIndexMax":2,
               "daytime":{"condition":{"text":"晴","code":"100"},"humidity":0.4,
                 "wind":{"direction":{"degree":315,"compass":"nw"},"speed":{"value":3.2,"unit":"m/s"},"scale":3},
                 "precipitation":{"amount":{"value":0,"unit":"mm"},"probability":0,"type":"none"}},
               "nighttime":{"condition":{"text":"晴间多云","code":"103"},"humidity":0.55,
                 "wind":{"direction":{"degree":300,"compass":"nw"},"speed":{"value":2.1,"unit":"m/s"},"scale":2}}}
            ]}
            """;

    /** mock HTTP 服务端。 */
    private MockRestServiceServer server;

    /** 被测 Provider。 */
    private QWeatherProvider provider;

    /**
     * 构建绑定 mock 服务端的 RestClient 与 Provider。
     */
    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://weather-mock");
        server = MockRestServiceServer.bindTo(builder).build();
        provider = new QWeatherProvider(builder.build(),
                new WeatherProperties("http://weather-mock", "test-key", 3000));
    }

    /**
     * 声明热门城市接口期望（需在任意请求发出前调用）。
     */
    private void expectCityCache() {
        server.expect(requestTo(GEO_URL))
                .andExpect(header("X-QW-Api-Key", "test-key"))
                .andRespond(withSuccess(GEO_JSON, MediaType.APPLICATION_JSON));
    }

    /**
     * 缓存按 name 建索引，经纬度格式化为 2 位小数。
     */
    @Test
    void loadCityCacheParsesAndRoundsCoordinates() {
        expectCityCache();

        provider.loadCityCache();

        assertEquals(Set.of("北京", "上海"), provider.supportedCities());
        CityInfo beijing = provider.findCity("北京").orElseThrow();
        assertEquals("39.90", beijing.lat());
        assertEquals("116.41", beijing.lon());
        assertEquals("北京", beijing.adm2());
        assertEquals("北京市", beijing.adm1());
        assertEquals("中国", beijing.country());
        assertFalse(provider.supportedCities().contains("广州"));
        server.verify();
    }

    /**
     * 日报请求携带 Key、天数、localTime、lang 参数，并正确解析响应。
     */
    @Test
    void getDailyForecastBuildsRequestAndParsesResponse() {
        expectCityCache();
        server.expect(requestTo(DAILY_URL))
                .andExpect(header("X-QW-Api-Key", "test-key"))
                .andRespond(withSuccess(DAILY_JSON, MediaType.APPLICATION_JSON));

        provider.loadCityCache();
        List<DailyWeather> forecast = provider.getDailyForecast("北京", 3);

        assertEquals(1, forecast.size());
        DailyWeather day = forecast.getFirst();
        assertEquals("2026-12-07", day.date());
        assertEquals("7", day.tempMax());
        assertEquals("-3", day.tempMin());
        assertEquals("晴", day.textDay());
        assertEquals("晴间多云", day.textNight());
        assertEquals("nw", day.windDirDay());
        assertEquals("3", day.windScaleDay());
        assertEquals("40%", day.humidity());
        server.verify();
    }

    /**
     * 城市搜索无结果时返回空列表，不发起天气请求。
     */
    @Test
    void unknownCityReturnsEmptyListAfterEmptyLookup() {
        expectCityCache();
        server.expect(requestTo(LOOKUP_URL)).andRespond(withSuccess(LOOKUP_EMPTY_JSON, MediaType.APPLICATION_JSON));

        provider.loadCityCache();

        assertTrue(provider.getDailyForecast("广州", 3).isEmpty());
        server.verify();
    }

    /**
     * 缓存未命中时调用城市搜索解析并写入缓存，第二次查询不再发起请求。
     */
    @Test
    void lookupResolvesUnknownCityAndCachesIt() {
        expectCityCache();
        server.expect(requestTo(LOOKUP_URL))
                .andExpect(header("X-QW-Api-Key", "test-key"))
                .andRespond(withSuccess(LOOKUP_JSON, MediaType.APPLICATION_JSON));

        provider.loadCityCache();
        CityInfo guangzhou = provider.findCity("广州").orElseThrow();

        assertEquals("广州", guangzhou.name());
        assertEquals("23.13", guangzhou.lat());
        assertEquals("113.26", guangzhou.lon());
        assertEquals("广东省", guangzhou.adm1());
        assertEquals(guangzhou, provider.findCity("广州").orElseThrow());
        assertTrue(provider.supportedCities().contains("广州"));
        server.verify();
    }

    /**
     * 日报查询遇非热门城市时先解析城市再查天气。
     */
    @Test
    void getDailyForecastResolvesCityOnDemand() {
        expectCityCache();
        server.expect(requestTo(LOOKUP_URL)).andRespond(withSuccess(LOOKUP_JSON, MediaType.APPLICATION_JSON));
        server.expect(requestTo(DAILY_URL_GUANGZHOU)).andRespond(withSuccess(DAILY_JSON, MediaType.APPLICATION_JSON));

        provider.loadCityCache();
        List<DailyWeather> forecast = provider.getDailyForecast("广州", 3);

        assertEquals(1, forecast.size());
        server.verify();
    }

    /**
     * 城市搜索两次失败后抛出 WeatherUnavailableException。
     */
    @Test
    void cityLookupFailureThrowsAfterRetry() {
        expectCityCache();
        server.expect(requestTo(LOOKUP_URL)).andRespond(withException(new IOException("失败1")));
        server.expect(requestTo(LOOKUP_URL)).andRespond(withException(new IOException("失败2")));

        provider.loadCityCache();

        assertThrows(WeatherUnavailableException.class, () -> provider.findCity("广州"));
        server.verify();
    }

    /**
     * 未配置 Key 时按需解析直接返回空，不发起请求。
     */
    @Test
    void findCityWithoutKeyReturnsEmpty() {
        QWeatherProvider noKey = new QWeatherProvider(
                RestClient.builder().baseUrl("http://weather-mock").build(),
                new WeatherProperties("http://weather-mock", "", 3000));

        assertTrue(noKey.findCity("广州").isEmpty());
    }

    /**
     * 空白城市名直接返回空，不发起请求。
     */
    @Test
    void blankCityNameReturnsEmpty() {
        expectCityCache();
        provider.loadCityCache();

        assertTrue(provider.findCity(" ").isEmpty());
        server.verify();
    }

    /**
     * 解析结果按输入名与解析名双 key 缓存，别名查询不再发起请求。
     */
    @Test
    void lookupCachesResolvedNameKey() {
        expectCityCache();
        server.expect(requestTo(LOOKUP_URL_LUOYANG_CITY))
                .andRespond(withSuccess(LOOKUP_LUOYANG_CITY_JSON, MediaType.APPLICATION_JSON));

        provider.loadCityCache();
        CityInfo fromAlias = provider.findCity("洛阳市").orElseThrow();

        assertEquals("洛阳", fromAlias.name());
        assertEquals(fromAlias, provider.findCity("洛阳").orElseThrow());
        server.verify();
    }

    /**
     * 首次调用失败后自动重试 1 次，第二次成功返回数据。
     */
    @Test
    void retriesOnceThenSucceeds() {
        expectCityCache();
        server.expect(requestTo(DAILY_URL)).andRespond(withException(new IOException("模拟超时")));
        server.expect(requestTo(DAILY_URL)).andRespond(withSuccess(DAILY_JSON, MediaType.APPLICATION_JSON));

        provider.loadCityCache();
        List<DailyWeather> forecast = provider.getDailyForecast("北京", 3);

        assertEquals(1, forecast.size());
        server.verify();
    }

    /**
     * 两次调用均失败时抛出 WeatherUnavailableException。
     */
    @Test
    void throwsWeatherUnavailableAfterTwoFailures() {
        expectCityCache();
        server.expect(requestTo(DAILY_URL)).andRespond(withException(new IOException("失败1")));
        server.expect(requestTo(DAILY_URL)).andRespond(withException(new IOException("失败2")));

        provider.loadCityCache();

        assertThrows(WeatherUnavailableException.class, () -> provider.getDailyForecast("北京", 3));
        server.verify();
    }
}
