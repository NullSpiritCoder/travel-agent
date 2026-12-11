package com.demo.travel.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会话实体，对应数据库表 conversation。
 */
@Data
@TableName("conversation")
public class ConversationEntity {

    /** 主键 ID，数据库自增。 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 会话所属 用户。 */
    private Long userId;

    /** 会话标题，由首条消息截断生成。 */
    private String title;

    /** 较早历史对话的滚动摘要（≤300 字，由模型压缩生成）。 */
    private String historySummary;

    /** 已压缩到的消息 ID：该 ID 及更早的消息不再以原文注入。 */
    private Long summaryUptoMessageId;

    /** 是否置顶：置顶会话在列表中优先展示。 */
    private Boolean pinned;

    /** 创建时间。 */
    private LocalDateTime createdAt;

    /** 最后更新时间：每轮对话落库时刷新，会话列表按它倒序排列。 */
    private LocalDateTime updatedAt;
}
