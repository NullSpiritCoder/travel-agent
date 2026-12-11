package com.demo.travel.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.demo.travel.entity.MessageEntity;
import com.demo.travel.mapper.MessageMapper;
import com.demo.travel.service.MessageService;
import com.demo.travel.vo.MessageVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 消息业务实现。
 */
@Slf4j
@Service
public class MessageServiceImpl extends ServiceImpl<MessageMapper, MessageEntity> implements MessageService {

    /**
     * 保存一条消息。
     *
     * @param conversationId 会话 ID
     * @param role           消息角色（user / assistant）
     * @param content        消息内容
     * @return 保存后的消息
     */
    @Override
    @Transactional
    public MessageVO save(Long conversationId, String role, String content) {
        MessageEntity entity = new MessageEntity();
        entity.setConversationId(conversationId);
        entity.setRole(role);
        entity.setContent(content);
        entity.setCreatedAt(LocalDateTime.now());
        save(entity);
        log.debug("message saved, id={}, conversationId={}, role={}", entity.getId(), conversationId, role);
        return toVO(entity);
    }

    /**
     * 查询会话下的全部历史消息，按创建时间升序。
     *
     * @param conversationId 会话 ID
     * @return 消息列表
     */
    @Override
    public List<MessageVO> listByConversationId(Long conversationId) {
        return list(Wrappers.<MessageEntity>lambdaQuery()
                .eq(MessageEntity::getConversationId, conversationId)
                .orderByAsc(MessageEntity::getCreatedAt)
                .orderByAsc(MessageEntity::getId))
                .stream()
                .map(this::toVO)
                .toList();
    }

    /**
     * 删除会话下的全部消息。
     *
     * @param conversationId 会话 ID
     */
    @Override
    @Transactional
    public void deleteByConversationId(Long conversationId) {
        remove(Wrappers.<MessageEntity>lambdaQuery()
                .eq(MessageEntity::getConversationId, conversationId));
        log.debug("messages deleted, conversationId={}", conversationId);
    }

    /**
     * 转换消息实体为视图对象。
     *
     * @param entity 消息实体
     * @return 消息视图对象
     */
    private MessageVO toVO(MessageEntity entity) {
        return new MessageVO(entity.getId(), entity.getConversationId(), entity.getRole(),
                entity.getContent(), entity.getCreatedAt());
    }
}
