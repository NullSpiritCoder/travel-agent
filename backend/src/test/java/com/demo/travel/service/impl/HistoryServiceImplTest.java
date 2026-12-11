package com.demo.travel.service.impl;

import com.demo.travel.entity.ConversationEntity;
import com.demo.travel.service.ConversationService;
import com.demo.travel.service.HistoryService.HistoryContext;
import com.demo.travel.service.HistoryService.HistoryMessage;
import com.demo.travel.service.MessageService;
import com.demo.travel.vo.MessageVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 历史组装单元测试：mock 会话/消息服务与摘要 ChatClient，覆盖阈值、压缩、降级与截断。
 */
class HistoryServiceImplTest {

    /** 测试会话 ID。 */
    private static final Long CONVERSATION_ID = 1L;

    /** mock 的会话业务。 */
    private ConversationService conversationService;

    /** mock 的消息业务。 */
    private MessageService messageService;

    /** mock 的摘要 ChatClient。 */
    private ChatClient chatClient;

    /** mock 的请求规格（fluent 链）。 */
    private ChatClient.ChatClientRequestSpec requestSpec;

    /** mock 的响应规格。 */
    private ChatClient.CallResponseSpec responseSpec;

    /** 被测历史服务。 */
    private HistoryServiceImpl historyService;

    /**
     * 构建被测服务并注入 mock 与配置阈值（5 对 / 3500 字符 / 摘要 300 字）。
     */
    @BeforeEach
    void setUp() {
        conversationService = mock(ConversationService.class);
        messageService = mock(MessageService.class);
        chatClient = mock(ChatClient.class);
        requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
        responseSpec = mock(ChatClient.CallResponseSpec.class);
        when(chatClient.prompt()).thenReturn(requestSpec);
        when(requestSpec.user(anyString())).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(responseSpec);

        historyService = new HistoryServiceImpl(conversationService, messageService);
        ReflectionTestUtils.setField(historyService, "chatClientSummary", chatClient);
        ReflectionTestUtils.setField(historyService, "triggerPairs", 5);
        ReflectionTestUtils.setField(historyService, "triggerChars", 3500);
        ReflectionTestUtils.setField(historyService, "summaryMaxChars", 300);
    }

    /**
     * 会话 ID 为空时返回空历史，且不访问任何依赖。
     */
    @Test
    void emptyWhenConversationIdNull() {
        HistoryContext context = historyService.build(null, () -> {
            throw new AssertionError("不应触发压缩");
        });
        assertTrue(context.isEmpty());
        verifyNoInteractions(conversationService, messageService, chatClient);
    }

    /**
     * 会话不存在时返回空历史。
     */
    @Test
    void emptyWhenConversationNotFound() {
        when(conversationService.getById(CONVERSATION_ID)).thenReturn(null);
        HistoryContext context = historyService.build(CONVERSATION_ID, null);
        assertTrue(context.isEmpty());
        verifyNoInteractions(messageService, chatClient);
    }

    /**
     * 未达阈值（4 对、字符不足）时不压缩，按摘要 + 原文注入。
     */
    @Test
    void belowThresholdKeepsRawMessages() {
        when(conversationService.getById(CONVERSATION_ID)).thenReturn(conversation("旧摘要", null));
        when(messageService.listByConversationId(CONVERSATION_ID)).thenReturn(pairs(4, "杭州 2 天", "行程：西湖"));
        AtomicBoolean compressCalled = new AtomicBoolean(false);

        HistoryContext context = historyService.build(CONVERSATION_ID, () -> compressCalled.set(true));

        assertFalse(compressCalled.get());
        assertEquals("旧摘要", context.summary());
        assertEquals(8, context.messages().size());
        verify(conversationService, never()).updateHistorySummary(any(), any(), any());
        verifyNoInteractions(chatClient);
    }

    /**
     * 未压缩达到 5 对时触发压缩：回调先执行，摘要落库到末条消息 ID，原文清空。
     */
    @Test
    void pairsThresholdTriggersCompression() {
        when(conversationService.getById(CONVERSATION_ID)).thenReturn(conversation(null, null));
        when(messageService.listByConversationId(CONVERSATION_ID)).thenReturn(pairs(5, "杭州 2 天", "行程：西湖"));
        when(responseSpec.content()).thenReturn("已将杭州 2 天行程规划完毕，用户偏好美食。");
        AtomicBoolean compressCalled = new AtomicBoolean(false);

        HistoryContext context = historyService.build(CONVERSATION_ID, () -> compressCalled.set(true));

        assertTrue(compressCalled.get());
        assertEquals("已将杭州 2 天行程规划完毕，用户偏好美食。", context.summary());
        assertTrue(context.messages().isEmpty());
        verify(conversationService).updateHistorySummary(
                CONVERSATION_ID, "已将杭州 2 天行程规划完毕，用户偏好美食。", 10L);
    }

    /**
     * 未压缩字符数达到 3500 时（仅 1 对）同样触发压缩。
     */
    @Test
    void charsThresholdTriggersCompression() {
        when(conversationService.getById(CONVERSATION_ID)).thenReturn(conversation("", null));
        when(messageService.listByConversationId(CONVERSATION_ID))
                .thenReturn(pairs(1, "问".repeat(1800), "答".repeat(1800)));
        when(responseSpec.content()).thenReturn("用户提出长问题，助手给出长方案。");

        HistoryContext context = historyService.build(CONVERSATION_ID, null);

        assertEquals("用户提出长问题，助手给出长方案。", context.summary());
        assertTrue(context.messages().isEmpty());
        verify(conversationService).updateHistorySummary(CONVERSATION_ID, "用户提出长问题，助手给出长方案。", 2L);
    }

    /**
     * 摘要调用抛异常时降级：返回原摘要 + 未压缩原文，不落库。
     */
    @Test
    void compressionFailureFallsBackToRaw() {
        when(conversationService.getById(CONVERSATION_ID)).thenReturn(conversation("旧摘要", 2L));
        when(messageService.listByConversationId(CONVERSATION_ID))
                .thenReturn(pairs(5, "杭州 2 天", "行程：西湖"));
        when(responseSpec.content()).thenThrow(new RuntimeException("LLM 超时"));

        HistoryContext context = historyService.build(CONVERSATION_ID, null);

        assertEquals("旧摘要", context.summary());
        // 已压缩到消息 2，剩余 8 条未压缩原文
        assertEquals(8, context.messages().size());
        verify(conversationService, never()).updateHistorySummary(any(), any(), any());
    }

    /**
     * 摘要输出为空白时同样走降级路径。
     */
    @Test
    void blankSummaryFallsBackToRaw() {
        when(conversationService.getById(CONVERSATION_ID)).thenReturn(conversation(null, null));
        when(messageService.listByConversationId(CONVERSATION_ID)).thenReturn(pairs(5, "杭州 2 天", "行程：西湖"));
        when(responseSpec.content()).thenReturn("   ");

        HistoryContext context = historyService.build(CONVERSATION_ID, null);

        assertEquals("", context.summary());
        assertEquals(10, context.messages().size());
        verify(conversationService, never()).updateHistorySummary(any(), any(), any());
    }

    /**
     * 摘要超过 300 字时截断后落库。
     */
    @Test
    void summaryTruncatedToMaxChars() {
        when(conversationService.getById(CONVERSATION_ID)).thenReturn(conversation(null, null));
        when(messageService.listByConversationId(CONVERSATION_ID)).thenReturn(pairs(5, "杭州 2 天", "行程：西湖"));
        when(responseSpec.content()).thenReturn("摘".repeat(500));

        HistoryContext context = historyService.build(CONVERSATION_ID, null);

        assertEquals(300, context.summary().length());
        verify(conversationService).updateHistorySummary(eq(CONVERSATION_ID), eq("摘".repeat(300)), eq(10L));
    }

    /**
     * 提示词块格式：摘要段 + 最近对话段，角色前缀正确。
     */
    @Test
    void promptBlockFormatsSummaryAndMessages() {
        HistoryContext withBoth = new HistoryContext("旧摘要", List.of(
                new HistoryMessage("user", "杭州 2 天"),
                new HistoryMessage("assistant", "行程：西湖")));
        assertEquals("【较早对话摘要】旧摘要\n【最近对话】\n用户：杭州 2 天\n助手：行程：西湖\n",
                withBoth.promptBlock());
        assertEquals("", HistoryContext.empty().promptBlock());
    }

    /**
     * 压缩判定边界：对数或字符任一到阈值即触发。
     */
    @Test
    void shouldCompressWhenPairsOrCharsReachThreshold() {
        assertTrue(HistoryServiceImpl.shouldCompress(5, 0, 5, 3500));
        assertTrue(HistoryServiceImpl.shouldCompress(0, 3500, 5, 3500));
        assertFalse(HistoryServiceImpl.shouldCompress(4, 3499, 5, 3500));
    }

    /**
     * 构造会话实体。
     *
     * @param summary 已有摘要（可为 null）
     * @param uptoId  已压缩到的消息 ID（可为 null）
     * @return 会话实体
     */
    private ConversationEntity conversation(String summary, Long uptoId) {
        ConversationEntity entity = new ConversationEntity();
        entity.setId(CONVERSATION_ID);
        entity.setTitle("测试会话");
        entity.setHistorySummary(summary);
        entity.setSummaryUptoMessageId(uptoId);
        return entity;
    }

    /**
     * 构造按一问一答成对排列的消息（ID 从 1 递增）。
     *
     * @param pairCount     对数
     * @param userText      用户消息内容
     * @param assistantText 助手消息内容
     * @return 消息列表
     */
    private List<MessageVO> pairs(int pairCount, String userText, String assistantText) {
        List<MessageVO> messages = new ArrayList<>();
        long id = 1;
        for (int i = 0; i < pairCount; i++) {
            messages.add(new MessageVO(id++, CONVERSATION_ID, "user", userText, null));
            messages.add(new MessageVO(id++, CONVERSATION_ID, "assistant", assistantText, null));
        }
        return messages;
    }
}
