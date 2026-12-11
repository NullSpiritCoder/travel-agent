package com.demo.travel.provider;

import com.demo.travel.provider.model.Attraction;

import java.util.List;

/**
 * 景点数据提供者接口。
 */
public interface AttractionProvider {

    /**
     * 查询城市景点列表。
     *
     * @param city 城市名称
     * @return 景点列表；城市无数据时返回空列表
     */
    List<Attraction> listByCity(String city);
}
