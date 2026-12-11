package com.demo.travel.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.demo.travel.common.ErrorCode;
import com.demo.travel.common.PlanException;
import com.demo.travel.entity.ConversationEntity;
import com.demo.travel.mapper.ConversationMapper;
import com.demo.travel.service.ConversationService;
import com.demo.travel.service.MessageService;
import com.demo.travel.vo.ConversationVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 会话业务实现：所有读写按登录用户隔离，非本人会话一律按不存在处理。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConversationServiceImpl extends ServiceImpl<ConversationMapper, ConversationEntity>
        implements ConversationService {

    /** 标题最大长度，与数据库字段 varchar(100) 保持一致。 */
    private static final int TITLE_MAX_LENGTH = 100;

    /** 首条消息为空时使用的默认标题。 */
    private static final String DEFAULT_TITLE = "新会话";

    /** 消息角色：用户。 */
    private static final String ROLE_USER = "user";

    /** 消息角色：助手。 */
    private static final String ROLE_ASSISTANT = "assistant";

    /** 会话不存在（或非本人）的提示文案。 */
    private static final String NOT_FOUND_MESSAGE = "会话不存在";

    /** 消息业务。 */
    private final MessageService messageService;

    /**
     * 创建会话，归属指定用户，标题由首条消息截断生成。
     *
     * @param userId       所属用户 ID
     * @param firstMessage 首条消息内容
     * @return 新建会话信息
     */
    @Override
    @Transactional
    public ConversationVO create(Long userId, String firstMessage) {
        ConversationEntity entity = new ConversationEntity();
        entity.setUserId(userId);
        entity.setTitle(buildTitle(firstMessage));
        entity.setPinned(false);
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(entity.getCreatedAt());
        save(entity);
        log.debug("conversation created, id={}, userId={}, title={}", entity.getId(), userId, entity.getTitle());
        return toVo(entity);
    }

    /**
     * 查询当前用户的会话列表：关键词为空查全部，否则按标题模糊匹配；置顶优先，再按最后更新时间倒序。
     *
     * @param userId  所属用户 ID
     * @param keyword 标题关键词（可为空）
     * @return 会话列表
     */
    @Override
    public List<ConversationVO> listConversations(Long userId, String keyword) {
        String kw = keyword == null ? "" : keyword.strip();
        List<ConversationEntity> entities = list(Wrappers.<ConversationEntity>lambdaQuery()
                .eq(ConversationEntity::getUserId, userId)
                .like(StringUtils.hasText(kw), ConversationEntity::getTitle, kw)
                .orderByDesc(ConversationEntity::getPinned)
                .orderByDesc(ConversationEntity::getUpdatedAt)
                .orderByDesc(ConversationEntity::getId));
        log.debug("conversations listed, userId={}, keyword={}, count={}", userId, kw, entities.size());
        return entities.stream().map(this::toVo).toList();
    }

    /**
     * 修改会话标题（不影响排序用的最后更新时间）。
     *
     * @param userId 所属用户 ID
     * @param id     会话 ID
     * @param title  新标题（去首尾空白后不能为空，超长截断）
     * @return 更新后的会话信息
     */
    @Override
    @Transactional
    public ConversationVO rename(Long userId, Long id, String title) {
        String newTitle = title == null ? "" : title.strip();
        if (!StringUtils.hasText(newTitle)) {
            throw new PlanException(ErrorCode.BAD_REQUEST, "标题不能为空");
        }
        ConversationEntity entity = ownedEntity(userId, id);
        if (newTitle.length() > TITLE_MAX_LENGTH) {
            newTitle = newTitle.substring(0, TITLE_MAX_LENGTH);
        }
        update(Wrappers.<ConversationEntity>lambdaUpdate()
                .eq(ConversationEntity::getId, id)
                .set(ConversationEntity::getTitle, newTitle));
        entity.setTitle(newTitle);
        log.debug("conversation renamed, id={}, title={}", id, newTitle);
        return toVo(entity);
    }

    /**
     * 设置会话置顶状态（不影响最后更新时间）。
     *
     * @param userId 所属用户 ID
     * @param id     会话 ID
     * @param pinned true=置顶，false=取消置顶
     * @return 更新后的会话信息
     */
    @Override
    @Transactional
    public ConversationVO updatePinned(Long userId, Long id, boolean pinned) {
        ConversationEntity entity = ownedEntity(userId, id);
        update(Wrappers.<ConversationEntity>lambdaUpdate()
                .eq(ConversationEntity::getId, id)
                .set(ConversationEntity::getPinned, pinned));
        entity.setPinned(pinned);
        log.debug("conversation pinned updated, id={}, pinned={}", id, pinned);
        return toVo(entity);
    }

    /**
     * 保存一轮对话：会话未提供时新建，再写入用户与助手两条消息；提供了会话则校验归属。
     *
     * @param userId         所属用户 ID
     * @param conversationId 会话 ID（可为空）
     * @param userMessage    用户消息
     * @param assistantReply 助手回复（rawText）
     * @return 实际使用的会话 ID
     */
    @Override
    @Transactional
    public Long saveExchange(Long userId, Long conversationId, String userMessage, String assistantReply) {
        Long targetId = conversationId == null
                ? create(userId, userMessage).id()
                : ownedEntity(userId, conversationId).getId();
        messageService.save(targetId, ROLE_USER, userMessage);
        messageService.save(targetId, ROLE_ASSISTANT, assistantReply);
        update(Wrappers.<ConversationEntity>lambdaUpdate()
                .eq(ConversationEntity::getId, targetId)
                .set(ConversationEntity::getUpdatedAt, LocalDateTime.now()));
        log.debug("exchange saved, conversationId={}", targetId);
        return targetId;
    }

    /**
     * 校验会话存在且属于指定用户，否则抛业务异常。
     *
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     */
    @Override
    public void assertOwned(Long userId, Long conversationId) {
        ownedEntity(userId, conversationId);
    }

    /**
     * 更新会话的历史摘要与已压缩位置。
     *
     * @param conversationId       会话 ID
     * @param summary              滚动摘要
     * @param summaryUptoMessageId 已压缩到的消息 ID
     */
    @Override
    @Transactional
    public void updateHistorySummary(Long conversationId, String summary, Long summaryUptoMessageId) {
        update(Wrappers.<ConversationEntity>lambdaUpdate()
                .eq(ConversationEntity::getId, conversationId)
                .set(ConversationEntity::getHistorySummary, summary)
                .set(ConversationEntity::getSummaryUptoMessageId, summaryUptoMessageId));
        log.debug("history summary updated, conversationId={}, uptoMessageId={}", conversationId, summaryUptoMessageId);
    }

    /**
     * 删除会话及其全部消息（不可恢复）。
     *
     * @param userId 所属用户 ID
     * @param id     会话 ID
     */
    @Override
    @Transactional
    public void delete(Long userId, Long id) {
        ownedEntity(userId, id);
        messageService.deleteByConversationId(id);
        removeById(id);
        log.debug("conversation deleted, id={}", id);
    }

    /**
     * 查询会话并校验归属；不存在或非本人抛业务异常。
     *
     * @param userId 所属用户 ID
     * @param id     会话 ID
     * @return 会话实体
     */
    private ConversationEntity ownedEntity(Long userId, Long id) {
        ConversationEntity entity = id == null ? null : getById(id);
        if (entity == null || !Objects.equals(entity.getUserId(), userId)) {
            throw new PlanException(ErrorCode.BAD_REQUEST, NOT_FOUND_MESSAGE);
        }
        return entity;
    }

    /**
     * 实体转视图对象。
     *
     * @param entity 会话实体
     * @return 会话视图对象
     */
    private ConversationVO toVo(ConversationEntity entity) {
        return new ConversationVO(entity.getId(), entity.getTitle(), entity.getCreatedAt(),
                entity.getUpdatedAt(), entity.getPinned());
    }

    /**
     * 根据首条消息生成会话标题：去首尾空白、超长截断、空值兜底。
     *
     * @param firstMessage 首条消息内容
     * @return 会话标题
     */
    private String buildTitle(String firstMessage) {
        if (firstMessage == null || firstMessage.isBlank()) {
            return DEFAULT_TITLE;
        }
        String trimmed = firstMessage.strip();
        return trimmed.length() > TITLE_MAX_LENGTH ? trimmed.substring(0, TITLE_MAX_LENGTH) : trimmed;
    }
}
