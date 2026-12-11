package com.demo.travel.vo;

import java.time.LocalDateTime;

/**
 * 消息视图对象。
 *
 * @param id             消息 ID
 * @param conversationId 所属会话 ID
 * @param role           消息角色（user / assistant）
 * @param content        消息内容
 * @param createdAt      创建时间
 */
public record MessageVO(Long id, Long conversationId, String role, String content, LocalDateTime createdAt) {
}
