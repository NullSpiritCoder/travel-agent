package com.demo.travel.dto;

/**
 * 登录请求。
 *
 * @param username 用户名
 * @param password 明文密码
 */
public record LoginRequest(String username, String password) {
}
