package com.demo.travel.service;

import java.util.Optional;

/**
 * 认证业务：登录（首次登录自动注册）、签发/校验令牌、退出登录。
 */
public interface AuthService {

    /**
     * 登录：用户名不存在时自动注册（登录即注册），存在时校验密码；同一用户重复登录会使旧令牌失效（单端登录）。
     *
     * @param username 用户名
     * @param password 明文密码
     * @return 登录结果（令牌 + 用户信息）
     */
    LoginResult login(String username, String password);

    /**
     * 退出登录：使令牌失效。
     *
     * @param token 令牌（可为 null，null 时忽略）
     */
    void logout(String token);

    /**
     * 校验令牌并返回会话用户。
     *
     * @param token 令牌（可为 null）
     * @return 会话用户；令牌无效时返回 {@link Optional#empty()}
     */
    Optional<SessionUser> resolve(String token);

    /**
     * 登录结果。
     *
     * @param token    令牌（随请求头 Authorization: Bearer 传入）
     * @param userId   用户 ID
     * @param username 用户名
     */
    record LoginResult(String token, Long userId, String username) {
    }

    /**
     * 会话用户。
     *
     * @param userId   用户 ID
     * @param username 用户名
     */
    record SessionUser(Long userId, String username) {
    }
}
