package com.demo.travel.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.demo.travel.entity.ConversationEntity;
import com.demo.travel.vo.ConversationVO;

import java.util.List;

/**
 * 会话业务接口：所有读写均按登录用户隔离。
 */
public interface ConversationService extends IService<ConversationEntity> {

    /**
     * 创建会话，标题由首条消息截断生成。
     *
     * @param userId       所属用户 ID
     * @param firstMessage 首条消息内容
     * @return 新建会话信息
     */
    ConversationVO create(Long userId, String firstMessage);

    /**
     * 查询当前用户的会话列表：关键词为空查全部，否则按标题模糊匹配；置顶优先，再按最后更新时间倒序。
     *
     * @param userId  所属用户 ID
     * @param keyword 标题关键词（可为空）
     * @return 会话列表
     */
    List<ConversationVO> listConversations(Long userId, String keyword);

    /**
     * 修改会话标题（不影响排序用的最后更新时间）；非本人会话按不存在处理。
     *
     * @param userId 所属用户 ID
     * @param id     会话 ID
     * @param title  新标题（去首尾空白后不能为空，超长截断）
     * @return 更新后的会话信息
     */
    ConversationVO rename(Long userId, Long id, String title);

    /**
     * 设置会话置顶状态（不影响最后更新时间）；非本人会话按不存在处理。
     *
     * @param userId 所属用户 ID
     * @param id     会话 ID
     * @param pinned true=置顶，false=取消置顶
     * @return 更新后的会话信息
     */
    ConversationVO updatePinned(Long userId, Long id, boolean pinned);

    /**
     * 删除会话及其全部消息（不可恢复）；非本人会话按不存在处理。
     *
     * @param userId 所属用户 ID
     * @param id     会话 ID
     */
    void delete(Long userId, Long id);

    /**
     * 保存一轮对话：会话未提供时新建，再写入用户与助手两条消息；提供了会话则校验归属。
     *
     * @param userId         所属用户 ID
     * @param conversationId 会话 ID（可为空）
     * @param userMessage    用户消息
     * @param assistantReply 助手回复（rawText）
     * @return 实际使用的会话 ID
     */
    Long saveExchange(Long userId, Long conversationId, String userMessage, String assistantReply);

    /**
     * 校验会话存在且属于指定用户，否则抛业务异常。
     *
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     */
    void assertOwned(Long userId, Long conversationId);

    /**
     * 更新会话的历史摘要与已压缩位置（历史压缩成功后调用，调用方需已校验归属）。
     *
     * @param conversationId       会话 ID
     * @param summary              滚动摘要
     * @param summaryUptoMessageId 已压缩到的消息 ID
     */
    void updateHistorySummary(Long conversationId, String summary, Long summaryUptoMessageId);
}
