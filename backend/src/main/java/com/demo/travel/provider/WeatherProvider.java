package com.demo.travel.provider;

import com.demo.travel.provider.model.CityInfo;
import com.demo.travel.provider.model.DailyWeather;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 天气数据提供者接口。
 */
public interface WeatherProvider {

    /**
     * 已缓存的城市名称集合（启动预热的全球热门城市 + 按需解析缓存），可用于判断天气服务是否就绪。
     *
     * @return 已缓存的城市名称集合
     */
    Set<String> supportedCities();

    /**
     * 按城市名称查询城市信息：命中缓存直接返回，未命中时调用城市搜索接口按需解析（支持全国城市）并写入缓存。
     *
     * @param cityName 城市名称
     * @return 城市信息；名称无法解析或天气服务未配置/不可用时返回 {@link Optional#empty()}
     */
    Optional<CityInfo> findCity(String cityName);

    /**
     * 查询城市未来数天的天气日报。
     *
     * @param cityName 城市名称（支持全国城市，内部自动解析）
     * @param days     预报天数
     * @return 每日天气列表；城市无法解析或数据为空时返回空列表
     */
    List<DailyWeather> getDailyForecast(String cityName, int days);
}
