package com.demo.travel.vo;

import java.util.List;

/**
 * 单日行程。
 *
 * @param day         第几天（从 1 开始连续编号）
 * @param attractions 当天景点（1–2 个）
 * @param routeNote   当天路线说明（如：上午 A；下午 B）
 */
public record DailyPlan(Integer day, List<PlannedAttraction> attractions, String routeNote) {
}
