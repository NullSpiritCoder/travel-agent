package com.demo.travel.service;

import com.demo.travel.common.PlanException;
import com.demo.travel.entity.ConversationEntity;
import com.demo.travel.mapper.ConversationMapper;
import com.demo.travel.vo.ConversationVO;
import com.demo.travel.vo.MessageVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 会话服务集成测试，验证 insert + select 往返；测试事务自动回滚。
 */
@SpringBootTest(properties = "spring.ai.openai.api-key=test-key")
@Transactional
class ConversationServiceTest {

    /** 被测会话服务。 */
    @Autowired
    private ConversationService conversationService;

    /** 会话 Mapper，用于直接查库校验。 */
    @Autowired
    private ConversationMapper conversationMapper;

    /** 消息服务，用于写入与查询历史消息。 */
    @Autowired
    private MessageService messageService;

    /**
     * 创建会话后按 ID 查回，校验标题与创建时间一致。
     */
    @Test
    void insertThenSelect() {
        ConversationVO created = conversationService.create(1L, "杭州 3 天，天气预报：小雨");
        assertNotNull(created.id());
        assertEquals("杭州 3 天，天气预报：小雨", created.title());

        ConversationEntity selected = conversationMapper.selectById(created.id());
        assertNotNull(selected);
        assertEquals(created.id(), selected.getId());
        assertEquals(created.title(), selected.getTitle());
        assertNotNull(selected.getCreatedAt());
    }

    /**
     * 校验标题关键词搜索（Mapper 侧过滤）与历史消息写入/升序查询。
     */
    @Test
    void searchConversationsAndListMessages() {
        ConversationVO beijing = conversationService.create(1L, "北京 2 天行程");
        conversationService.create(1L, "杭州 3 天行程");

        List<ConversationVO> hits = conversationService.listConversations(1L, "北京");
        assertTrue(hits.stream().anyMatch(item -> item.id().equals(beijing.id())));
        assertTrue(hits.stream().allMatch(item -> item.title().contains("北京")));

        messageService.save(beijing.id(), "user", "北京 2 天");
        messageService.save(beijing.id(), "assistant", "第一天：天安门广场");
        List<MessageVO> messages = messageService.listByConversationId(beijing.id());
        assertEquals(2, messages.size());
        assertEquals("user", messages.get(0).role());
        assertEquals("assistant", messages.get(1).role());
    }

    /**
     * 置顶会话排在最前；取消置顶后恢复按最近更新倒序。
     */
    @Test
    void pinnedConversationComesFirst() {
        ConversationVO older = conversationService.create(1L, "置顶用例 A");
        ConversationVO newer = conversationService.create(1L, "置顶用例 B");

        List<ConversationVO> ordered = conversationService.listConversations(1L, "置顶用例");
        assertEquals(newer.id(), ordered.get(0).id());

        conversationService.updatePinned(1L, older.id(), true);
        ordered = conversationService.listConversations(1L, "置顶用例");
        assertEquals(older.id(), ordered.get(0).id());
        assertTrue(ordered.get(0).pinned());

        conversationService.updatePinned(1L, older.id(), false);
        ordered = conversationService.listConversations(1L, "置顶用例");
        assertEquals(newer.id(), ordered.get(0).id());
    }

    /**
     * 新消息落库刷新最后更新时间，使刚对话过的会话排到最前。
     */
    @Test
    void saveExchangeTouchesUpdatedAtForOrdering() {
        ConversationVO first = conversationService.create(1L, "排序用例 A");
        conversationService.create(1L, "排序用例 B");

        conversationService.saveExchange(1L, first.id(), "排序用例 A", "回复");

        List<ConversationVO> ordered = conversationService.listConversations(1L, "排序用例");
        assertEquals(first.id(), ordered.get(0).id());
        assertTrue(!ordered.get(0).updatedAt().isBefore(ordered.get(1).updatedAt()));
    }

    /**
     * 修改标题生效（去首尾空白），空标题被拒绝。
     */
    @Test
    void renameUpdatesTitleAndRejectsBlank() {
        ConversationVO created = conversationService.create(1L, "原标题");

        ConversationVO renamed = conversationService.rename(1L, created.id(), "  北京 5 天亲子游  ");
        assertEquals("北京 5 天亲子游", renamed.title());
        assertEquals("北京 5 天亲子游", conversationService.listConversations(1L, "亲子游").get(0).title());

        assertThrows(PlanException.class, () -> conversationService.rename(1L, created.id(), "   "));
    }

    /**
     * 删除会话同时清空其消息；删除不存在的会话抛业务异常。
     */
    @Test
    void deleteRemovesConversationAndMessages() {
        ConversationVO created = conversationService.create(1L, "删除用例");
        conversationService.saveExchange(1L, created.id(), "删除用例", "回复");
        assertEquals(2, messageService.listByConversationId(created.id()).size());

        conversationService.delete(1L, created.id());

        assertNull(conversationMapper.selectById(created.id()));
        assertTrue(messageService.listByConversationId(created.id()).isEmpty());
        assertThrows(PlanException.class, () -> conversationService.delete(1L, created.id()));
    }

    /**
     * 会话按用户隔离：他人会话不可见、不可改、不可删、不可写消息。
     */
    @Test
    void conversationsAreIsolatedPerUser() {
        ConversationVO owned = conversationService.create(1L, "隔离用例");

        assertTrue(conversationService.listConversations(2L, "隔离用例").isEmpty());
        assertThrows(PlanException.class, () -> conversationService.rename(2L, owned.id(), "偷改"));
        assertThrows(PlanException.class, () -> conversationService.updatePinned(2L, owned.id(), true));
        assertThrows(PlanException.class, () -> conversationService.delete(2L, owned.id()));
        assertThrows(PlanException.class, () -> conversationService.saveExchange(2L, owned.id(), "消息", "回复"));
        assertThrows(PlanException.class, () -> conversationService.assertOwned(2L, owned.id()));
        conversationService.assertOwned(1L, owned.id());
    }
}
