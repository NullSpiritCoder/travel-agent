package com.demo.travel.service.impl;

import com.demo.travel.entity.ConversationEntity;
import com.demo.travel.service.ConversationService;
import com.demo.travel.service.HistoryService;
import com.demo.travel.service.MessageService;
import com.demo.travel.vo.MessageVO;
import jakarta.annotation.Resource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 历史对话组装实现：未压缩对话达到阈值（对数或字符数）时，请求前同步压缩为 ≤maxChars 字的滚动摘要，
 * 其余情况以「摘要 + 未压缩原文」注入；压缩失败降级为原文注入，不阻塞聊天主链路。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HistoryServiceImpl implements HistoryService {

    /**
     * 已有摘要为空时的占位文案。
     */
    private static final String NO_SUMMARY = "无";

    /**
     * 摘要输出为空的异常提示（触发降级）。
     */
    private static final String EMPTY_SUMMARY = "摘要输出为空";

    /**
     * 会话业务。
     */
    private final ConversationService conversationService;

    /**
     * 消息业务。
     */
    private final MessageService messageService;

    /**
     * 摘要专用 ChatClient（温度 0、关闭思考、限制输出长度）。
     */
    @Resource
    private ChatClient chatClientSummary;

    /**
     * 触发压缩的未压缩对话对数阈值。
     */
    @Value("${history.summary.trigger-pairs:5}")
    private int triggerPairs;

    /**
     * 触发压缩的未压缩字符数阈值。
     */
    @Value("${history.summary.trigger-chars:3500}")
    private int triggerChars;

    /**
     * 摘要最大字符数（超出截断，同时约束模型输出）。
     */
    @Value("${history.summary.max-chars:300}")
    private int summaryMaxChars;

    /**
     * 组装会话历史；未压缩对话达到阈值时先同步压缩（压缩前回调通知调用方）。
     *
     * @param conversationId  会话 ID（可为 null）
     * @param onCompressStart 压缩开始前的回调（可为 null）
     * @return 历史上下文
     */
    @Override
    public HistoryContext build(Long conversationId, Runnable onCompressStart) {
        if (conversationId == null) {
            return HistoryContext.empty();
        }
        ConversationEntity conversation = conversationService.getById(conversationId);
        if (conversation == null) {
            return HistoryContext.empty();
        }
        String summary = StringUtils.hasText(conversation.getHistorySummary()) ? conversation.getHistorySummary() : "";
        List<MessageVO> pending = pendingMessages(conversationId, conversation.getSummaryUptoMessageId());
        int pairs = pending.size() / 2;
        int chars = totalChars(pending);
        if (!shouldCompress(pairs, chars, triggerPairs, triggerChars)) {
            return new HistoryContext(summary, toHistoryMessages(pending));
        }
        log.info("历史压缩触发: conversationId={}, 未压缩 {} 条 / {} 字符（阈值 {} 对 / {} 字符）",
                conversationId, pending.size(), chars, triggerPairs, triggerChars);
        if (onCompressStart != null) {
            onCompressStart.run();
        }
        try {
            long startedAt = System.currentTimeMillis();
            String compressed = summarize(summary, pending);
            Long lastMessageId = pending.getLast().id();
            conversationService.updateHistorySummary(conversationId, compressed, lastMessageId);
            log.info("历史压缩完成: conversationId={}, 摘要 {} 字, 压缩至消息 {}, 耗时={}ms",
                    conversationId, compressed.length(), lastMessageId, System.currentTimeMillis() - startedAt);
            return new HistoryContext(compressed, List.of());
        } catch (Exception e) {
            log.warn("历史压缩失败，本轮按未压缩原文注入: conversationId={}, {}", conversationId, e.getMessage());
            return new HistoryContext(summary, toHistoryMessages(pending));
        }
    }

    /**
     * 判断是否触发压缩：未压缩对数或字符数任一达到阈值。
     *
     * @param pairs        未压缩对话对数
     * @param chars        未压缩字符数
     * @param triggerPairs 对数阈值
     * @param triggerChars 字符数阈值
     * @return true 表示触发压缩
     */
    static boolean shouldCompress(int pairs, int chars, int triggerPairs, int triggerChars) {
        return pairs >= triggerPairs || chars >= triggerChars;
    }

    /**
     * 查询未压缩的消息（ID 大于已压缩位置），按时间升序。
     *
     * @param conversationId 会话 ID
     * @param uptoMessageId  已压缩到的消息 ID（可为 null）
     * @return 未压缩消息
     */
    private List<MessageVO> pendingMessages(Long conversationId, Long uptoMessageId) {
        List<MessageVO> all = messageService.listByConversationId(conversationId);
        if (uptoMessageId == null) {
            return all;
        }
        return all.stream().filter(message -> message.id() > uptoMessageId).toList();
    }

    /**
     * 统计消息总字符数（null 内容按 0 计）。
     *
     * @param messages 消息列表
     * @return 字符总数
     */
    private int totalChars(List<MessageVO> messages) {
        return messages.stream().mapToInt(message -> message.content() == null ? 0 : message.content().length()).sum();
    }

    /**
     * 转换为历史消息记录。
     *
     * @param messages 消息列表
     * @return 历史消息列表
     */
    private List<HistoryMessage> toHistoryMessages(List<MessageVO> messages) {
        return messages.stream()
                .map(message -> new HistoryMessage(message.role(), message.content() == null ? "" : message.content()))
                .toList();
    }

    /**
     * 调用模型生成滚动摘要；输出为空或超长时截断/抛出降级。
     *
     * @param oldSummary 已有摘要（可为空串）
     * @param pending    待压缩消息
     * @return 摘要正文（≤maxChars 字）
     */
    private String summarize(String oldSummary, List<MessageVO> pending) {
        String prompt = buildSummaryPrompt(oldSummary, pending);
        log.info("历史摘要 LLM 调用: prompt {} 字", prompt.length());
        String text = chatClientSummary.prompt().user(prompt).call().content();
        log.info("历史摘要 LLM 输出: {} 字", text == null ? 0 : text.length());
        String summary = normalizeSummary(text);
        if (!StringUtils.hasText(summary)) {
            throw new IllegalStateException(EMPTY_SUMMARY);
        }
        return summary;
    }

    /**
     * 构建摘要提示词：定向保留旅行事实（城市/天数/天气/偏好/最近方案结论/被否建议）。
     *
     * @param oldSummary 已有摘要
     * @param pending    待压缩消息
     * @return 提示词
     */
    private String buildSummaryPrompt(String oldSummary, List<MessageVO> pending) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("请把下面的历史对话压缩为不超过 ").append(summaryMaxChars).append(" 字的中文摘要。\n");
        prompt.append("要求：\n");
        prompt.append("1) 只输出摘要正文，不要代码块，不要额外解释；\n");
        prompt.append("2) 必须保留：已确认的城市/天数/天气、用户偏好与约束、最近一次行程方案的结论")
                .append("（明确写出已为哪个城市规划过几天行程）、用户否决过的建议；\n");
        prompt.append("3) 合并【已有摘要】，不要重复罗列细节。\n\n");
        prompt.append("【已有摘要】\n").append(StringUtils.hasText(oldSummary) ? oldSummary : NO_SUMMARY).append("\n\n");
        prompt.append("【待压缩对话】\n");
        for (MessageVO message : pending) {
            prompt.append(ROLE_USER.equals(message.role()) ? USER_PREFIX : ASSISTANT_PREFIX)
                    .append(message.content()).append('\n');
        }
        return prompt.toString();
    }

    /**
     * 规整摘要输出：去除代码围栏、首尾空白，超长截断。
     *
     * @param text 模型原始输出
     * @return 摘要正文
     */
    private String normalizeSummary(String text) {
        String summary = text == null ? "" : text.strip();
        if (summary.startsWith("```")) {
            int firstNewline = summary.indexOf('\n');
            int lastFence = summary.lastIndexOf("```");
            if (firstNewline >= 0 && lastFence > firstNewline) {
                summary = summary.substring(firstNewline + 1, lastFence).strip();
            }
        }
        return summary.length() > summaryMaxChars ? summary.substring(0, summaryMaxChars) : summary;
    }
}
