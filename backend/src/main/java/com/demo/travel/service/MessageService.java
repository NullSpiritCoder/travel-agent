package com.demo.travel.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.demo.travel.entity.MessageEntity;
import com.demo.travel.vo.MessageVO;

import java.util.List;

/**
 * 消息业务接口。
 */
public interface MessageService extends IService<MessageEntity> {

    /**
     * 保存一条消息。
     *
     * @param conversationId 会话 ID
     * @param role           消息角色（user / assistant）
     * @param content        消息内容
     * @return 保存后的消息
     */
    MessageVO save(Long conversationId, String role, String content);

    /**
     * 查询会话下的全部历史消息，按创建时间升序。
     *
     * @param conversationId 会话 ID
     * @return 消息列表
     */
    List<MessageVO> listByConversationId(Long conversationId);

    /**
     * 删除会话下的全部消息。
     *
     * @param conversationId 会话 ID
     */
    void deleteByConversationId(Long conversationId);
}
