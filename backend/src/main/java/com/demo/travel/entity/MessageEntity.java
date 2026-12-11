package com.demo.travel.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 消息实体，对应数据库表 message。
 */
@Data
@TableName("message")
public class MessageEntity {

    /** 主键 ID，数据库自增。 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属会话 ID。 */
    private Long conversationId;

    /** 消息角色（user / assistant）。 */
    private String role;

    /** 消息内容。 */
    private String content;

    /** 创建时间。 */
    private LocalDateTime createdAt;
}
