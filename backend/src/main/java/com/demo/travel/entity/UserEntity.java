package com.demo.travel.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户实体，对应数据库表 user_account。
 */
@Data
@TableName("user_account")
public class UserEntity {

    /** 主键 ID，数据库自增。 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用户名，唯一。 */
    private String username;

    /** 密码哈希，明文不落库。 */
    private String password;

    /** 邮箱。 */
    private String email;

    /** 是否启用。 */
    private Boolean enabled;

    /** 创建时间。 */
    private LocalDateTime createdAt;
}
