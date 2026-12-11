package com.demo.travel.provider.model;

/**
 * 城市信息。
 *
 * @param name    城市名称（缓存 key）
 * @param lat     纬度（保留 2 位小数）
 * @param lon     经度（保留 2 位小数）
 * @param adm2    上级行政区（市级）
 * @param adm1    上级行政区（省级）
 * @param country 国家
 */
public record CityInfo(String name, String lat, String lon, String adm2, String adm1, String country) {
}
