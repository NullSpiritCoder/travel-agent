package com.demo.travel.vo;

/**
 * 方案中的景点条目（只保留前端展示所需字段，不暴露内部标签）。
 *
 * @param name    景点名称
 * @param type    景点类型
 * @param address 景点地址
 */
public record PlannedAttraction(String name, String type, String address) {
}
