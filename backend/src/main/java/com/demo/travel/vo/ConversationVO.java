package com.demo.travel.vo;

import java.time.LocalDateTime;

/**
 * 会话视图对象。
 *
 * @param id        会话 ID
 * @param title     会话标题
 * @param createdAt 创建时间
 * @param updatedAt 最后更新时间（列表排序依据：最近对话的排最前）
 * @param pinned    是否置顶（置顶会话优先展示）
 */
public record ConversationVO(Long id, String title, LocalDateTime createdAt,
                             LocalDateTime updatedAt, Boolean pinned) {
}
