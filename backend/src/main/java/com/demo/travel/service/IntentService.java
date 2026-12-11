package com.demo.travel.service;

import com.demo.travel.vo.IntentResult;

/**
 * 意图识别：判断用户消息意图并抽取规划槽位（城市 / 天数 / 天气文本）。
 */
public interface IntentService {

    /**
     * 识别用户消息的意图与槽位。
     *
     * @param message      用户消息
     * @param historyBlock 历史提示词块（摘要 + 最近对话；无历史时为空串，用于跨轮补槽与理解指代）
     * @return 意图识别结果（intent 保证落在 plan / weather / attraction / chat 内，失败兜底 chat）
     */
    IntentResult recognize(String message, String historyBlock);
}
