package com.demo.travel.vo;

/**
 * 意图识别结果。
 *
 * @param intent      意图：plan / weather / attraction / chat
 * @param city        用户提到的城市（未提到为 null）
 * @param days        用户提到的游玩天数（未提到为 null，越界值由调用方判断）
 * @param weatherText 用户提供的天气文本（未提供为空串）
 * @param reply       意图为 plan 但槽位缺失时给用户的追问（无需追问为空串）
 */
public record IntentResult(String intent, String city, Integer days, String weatherText, String reply) {
}
