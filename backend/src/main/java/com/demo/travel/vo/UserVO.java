package com.demo.travel.vo;

import java.time.LocalDateTime;

/**
 * 用户视图对象，不包含密码等敏感字段。
 *
 * @param id        用户 ID
 * @param username  用户名
 * @param email     邮箱
 * @param enabled   是否启用
 * @param createdAt 创建时间
 */
public record UserVO(Long id, String username, String email, Boolean enabled, LocalDateTime createdAt) {
}
