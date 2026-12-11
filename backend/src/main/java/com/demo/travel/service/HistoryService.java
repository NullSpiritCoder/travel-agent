package com.demo.travel.service;

import java.util.List;

/**
 * 历史对话组装：按「摘要 + 未压缩原文」组装注入内容；未压缩量达到阈值时，在请求前同步压缩为短摘要。
 */
public interface HistoryService {

    /** 消息角色：用户。 */
    String ROLE_USER = "user";

    /** 提示词块中的用户前缀。 */
    String USER_PREFIX = "用户：";

    /** 提示词块中的助手前缀。 */
    String ASSISTANT_PREFIX = "助手：";

    /**
     * 组装会话历史；未压缩对话达到触发阈值时先调用模型压缩（压缩开始前回调通知调用方）。
     *
     * @param conversationId  会话 ID（可为 null；为 null 或会话不存在时返回空历史）
     * @param onCompressStart 压缩开始前的回调（用于推送 SSE 状态提示；可为 null）
     * @return 历史上下文（压缩成功时只含摘要，失败时回退为原文）
     */
    HistoryContext build(Long conversationId, Runnable onCompressStart);

    /**
     * 历史上下文。
     *
     * @param summary  较早对话的滚动摘要（可为空串）
     * @param messages 尚未压缩的对话消息（一问一答成对出现）
     */
    record HistoryContext(String summary, List<HistoryMessage> messages) {

        /**
         * 空历史。
         *
         * @return 无摘要、无消息的上下文
         */
        public static HistoryContext empty() {
            return new HistoryContext("", List.of());
        }

        /**
         * 判断历史是否为空。
         *
         * @return true 表示既无摘要也无最近消息
         */
        public boolean isEmpty() {
            return (summary == null || summary.isEmpty()) && messages.isEmpty();
        }

        /**
         * 拼装为提示词块，供意图识别 / 规划 / agent 三个调用共用；空历史返回空串。
         *
         * @return 提示词块（【较早对话摘要】…【最近对话】用户：…助手：…）
         */
        public String promptBlock() {
            if (isEmpty()) {
                return "";
            }
            StringBuilder block = new StringBuilder();
            if (summary != null && !summary.isEmpty()) {
                block.append("【较早对话摘要】").append(summary).append('\n');
            }
            if (!messages.isEmpty()) {
                block.append("【最近对话】\n");
                for (HistoryMessage message : messages) {
                    block.append(ROLE_USER.equals(message.role()) ? USER_PREFIX : ASSISTANT_PREFIX)
                            .append(message.content()).append('\n');
                }
            }
            return block.toString();
        }
    }

    /**
     * 单条历史消息。
     *
     * @param role    角色（user / assistant）
     * @param content 内容
     */
    record HistoryMessage(String role, String content) {
    }
}
