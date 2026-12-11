package com.demo.travel.service.impl;

import com.demo.travel.common.CollectingSink;
import com.demo.travel.common.ErrorCode;
import com.demo.travel.common.PlanException;
import com.demo.travel.dto.ChatRequest;
import com.demo.travel.provider.WeatherProvider;
import com.demo.travel.provider.WeatherUnavailableException;
import com.demo.travel.provider.model.CityInfo;
import com.demo.travel.service.ConversationService;
import com.demo.travel.service.HistoryService;
import com.demo.travel.service.IntentService;
import com.demo.travel.service.PlanOrchestratorService;
import com.demo.travel.service.PlanOrchestratorService.PlanPreparation;
import com.demo.travel.vo.IntentResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ChatEntryServiceImpl 单元测试：mock 依赖，覆盖规划槽位校验（城市解析 / 降级放行 / 天数越界）。
 */
class ChatEntryServiceImplTest {

    /** 测试用用户消息。 */
    private static final String USER_MESSAGE = "帮我规划一下行程";

    /** 城市无法识别的固定提示。 */
    private static final String UNKNOWN_CITY_TEXT = "无法识别城市：火星，请确认城市名称后重新告诉我";

    /** 天数越界的固定提示。 */
    private static final String CLARIFY_DAYS_TEXT = "游玩天数需在 1–7 天之间，请重新告诉我";

    /** 北京城市信息（用于城市解析命中）。 */
    private static final CityInfo BEIJING = new CityInfo("北京", "39.90", "116.41", "北京", "北京市", "中国");

    /** 洛阳城市信息（用于城市解析命中）。 */
    private static final CityInfo LUOYANG = new CityInfo("洛阳", "34.62", "112.45", "洛阳", "河南省", "中国");

    /** mock 意图识别服务。 */
    private IntentService intentService;

    /** mock 规划编排服务。 */
    private PlanOrchestratorService planOrchestratorService;

    /** mock 会话业务。 */
    private ConversationService conversationService;

    /** mock 历史对话组装。 */
    private HistoryService historyService;

    /** mock 天气提供者。 */
    private WeatherProvider weatherProvider;

    /** 被测聊天入口。 */
    private ChatEntryServiceImpl chatEntryService;

    /**
     * 构建被测实例并打桩公共依赖（空历史、落库返回会话 ID）。
     */
    @BeforeEach
    void setUp() {
        intentService = mock(IntentService.class);
        planOrchestratorService = mock(PlanOrchestratorService.class);
        conversationService = mock(ConversationService.class);
        historyService = mock(HistoryService.class);
        weatherProvider = mock(WeatherProvider.class);
        chatEntryService = new ChatEntryServiceImpl(intentService, planOrchestratorService,
                conversationService, historyService, weatherProvider);
        when(historyService.build(any(), any())).thenReturn(HistoryService.HistoryContext.empty());
        when(conversationService.saveExchange(any(), any(), anyString(), anyString())).thenReturn(1L);
    }

    /**
     * 以指定意图结果发起一次聊天，返回收集事件。
     *
     * @param city        城市（可为 null）
     * @param days        天数（可为 null）
     * @param intentReply 意图识别给出的追问
     * @return 事件收集通道
     */
    private CollectingSink handlePlanRequest(String city, Integer days, String intentReply) {
        when(intentService.recognize(anyString(), anyString()))
                .thenReturn(new IntentResult("plan", city, days, "", intentReply));
        CollectingSink sink = new CollectingSink();
        chatEntryService.handle(new ChatRequest(null, USER_MESSAGE, false, true), 1L, sink);
        return sink;
    }

    /**
     * 打桩规划生成：prepare 返回固定事实包，流式生成返回固定正文。
     */
    private void stubPlanGeneration() {
        PlanPreparation preparation = new PlanPreparation("洛阳", 3, "晴",
                List.of("带伞"), null, USER_MESSAGE, "prompt");
        when(planOrchestratorService.prepare(anyString(), anyInt(), anyString(), anyString(), anyString(), anyBoolean()))
                .thenReturn(preparation);
        when(planOrchestratorService.streamPlanText(any(), anyBoolean())).thenReturn(Flux.just("行程正文"));
    }

    /**
     * 城市无法解析时直接回固定提示并落库，不进入规划生成。
     */
    @Test
    void unresolvableCityReturnsUnknownCityMessageWithoutPlanning() {
        when(weatherProvider.supportedCities()).thenReturn(Set.of("北京"));
        when(weatherProvider.findCity("火星")).thenReturn(Optional.empty());

        CollectingSink sink = handlePlanRequest("火星", 3, "");

        assertEquals(UNKNOWN_CITY_TEXT, sink.toReply().rawText());
        verify(planOrchestratorService, never()).prepare(anyString(), anyInt(), anyString(), anyString(), anyString(), anyBoolean());
        verify(conversationService).saveExchange(eq(1L), isNull(), eq(USER_MESSAGE), eq(UNKNOWN_CITY_TEXT));
    }

    /**
     * 引用非本人会话时直接返回错误事件，不做历史加载与意图识别。
     */
    @Test
    void notOwnedConversationStopsWithError() {
        doThrow(new PlanException(ErrorCode.BAD_REQUEST, "会话不存在"))
                .when(conversationService).assertOwned(1L, 99L);

        CollectingSink sink = new CollectingSink();
        chatEntryService.handle(new ChatRequest(99L, USER_MESSAGE, false, true), 1L, sink);

        assertTrue(sink.failed());
        assertEquals(ErrorCode.BAD_REQUEST.code(), sink.errorCode());
        verify(intentService, never()).recognize(anyString(), anyString());
        verify(historyService, never()).build(any(), any());
    }

    /**
     * 城市可解析时放行进入规划生成。
     */
    @Test
    void resolvedCityProceedsToPlanGeneration() {
        when(weatherProvider.supportedCities()).thenReturn(Set.of("北京"));
        when(weatherProvider.findCity("洛阳")).thenReturn(Optional.of(LUOYANG));
        stubPlanGeneration();

        CollectingSink sink = handlePlanRequest("洛阳", 3, "");

        assertEquals("行程正文", sink.toReply().rawText());
        verify(planOrchestratorService).prepare(eq("洛阳"), eq(3), eq(""), eq(USER_MESSAGE), eq(""), eq(false));
    }

    /**
     * 天气服务未就绪（缓存为空）时跳过城市校验，规划按无天气降级继续。
     */
    @Test
    void emptyWeatherCacheSkipsCityValidation() {
        when(weatherProvider.supportedCities()).thenReturn(Set.of());
        stubPlanGeneration();

        CollectingSink sink = handlePlanRequest("洛阳", 3, "");

        assertEquals("行程正文", sink.toReply().rawText());
        verify(weatherProvider, never()).findCity(anyString());
    }

    /**
     * 城市搜索接口不可用时跳过校验，规划按无天气降级继续。
     */
    @Test
    void cityLookupFailureSkipsValidationAndPlans() {
        when(weatherProvider.supportedCities()).thenReturn(Set.of("北京"));
        when(weatherProvider.findCity("洛阳"))
                .thenThrow(new WeatherUnavailableException("mock 城市搜索失败", null));
        stubPlanGeneration();

        CollectingSink sink = handlePlanRequest("洛阳", 3, "");

        assertEquals("行程正文", sink.toReply().rawText());
    }

    /**
     * 缺少城市时优先采用意图识别的追问文案。
     */
    @Test
    void missingCityUsesIntentReply() {
        CollectingSink sink = handlePlanRequest(null, 3, "请问想去哪个城市玩？");

        assertEquals("请问想去哪个城市玩？", sink.toReply().rawText());
        verify(planOrchestratorService, never()).prepare(anyString(), anyInt(), anyString(), anyString(), anyString(), anyBoolean());
    }

    /**
     * 天数越界时返回固定追问，不进入规划生成。
     */
    @Test
    void daysOutOfRangeReturnsClarifyMessage() {
        when(weatherProvider.supportedCities()).thenReturn(Set.of("北京"));
        when(weatherProvider.findCity("北京")).thenReturn(Optional.of(BEIJING));

        CollectingSink sink = handlePlanRequest("北京", 9, "");

        assertEquals(CLARIFY_DAYS_TEXT, sink.toReply().rawText());
        verify(planOrchestratorService, never()).prepare(anyString(), anyInt(), anyString(), anyString(), anyString(), anyBoolean());
    }
}
