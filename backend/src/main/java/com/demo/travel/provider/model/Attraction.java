package com.demo.travel.provider.model;

/**
 * 景点信息。
 *
 * @param name         景点名称
 * @param type         景点类型（如 历史古迹 / 山岳 / 海滨，供规则引擎匹配）
 * @param address      景点地址
 * @param outdoor      是否室外景点（降水日排室外时提示室内备选）
 * @param walkingLevel 步行强度（LOW/MEDIUM/HIGH）
 */
public record Attraction(String name, String type, String address, boolean outdoor, WalkingLevel walkingLevel) {
}
