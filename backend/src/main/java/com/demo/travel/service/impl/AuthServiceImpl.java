package com.demo.travel.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.demo.travel.common.ErrorCode;
import com.demo.travel.common.PlanException;
import com.demo.travel.entity.UserEntity;
import com.demo.travel.security.PasswordHasher;
import com.demo.travel.service.AuthService;
import com.demo.travel.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 认证业务实现：登录即注册；令牌为内存态（重启失效），演示项目不落库；同一用户仅保留最新登录（旧令牌失效）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    /** 用户名最大长度，与数据库字段 varchar(50) 保持一致。 */
    private static final int USERNAME_MAX_LENGTH = 50;

    /** 密码最小长度。 */
    private static final int PASSWORD_MIN_LENGTH = 6;

    /** 密码最大长度。 */
    private static final int PASSWORD_MAX_LENGTH = 64;

    /** 用户业务。 */
    private final UserService userService;

    /** 密码哈希工具。 */
    private final PasswordHasher passwordHasher;

    /** 令牌会话存储（token → 会话用户）。 */
    private final Map<String, SessionUser> sessions = new ConcurrentHashMap<>();

    /**
     * 登录：用户名不存在时自动注册（登录即注册），存在时校验密码与启用状态；
     * 同一用户重复登录时移除其全部旧令牌，保证同一账号仅一处在线。
     *
     * @param username 用户名
     * @param password 明文密码
     * @return 登录结果（令牌 + 用户信息）
     */
    @Override
    @Transactional
    public LoginResult login(String username, String password) {
        String name = username == null ? "" : username.strip();
        if (!StringUtils.hasText(name) || name.length() > USERNAME_MAX_LENGTH) {
            throw new PlanException(ErrorCode.BAD_REQUEST, "用户名不能为空且不超过 50 个字符");
        }
        if (password == null || password.length() < PASSWORD_MIN_LENGTH
                || password.length() > PASSWORD_MAX_LENGTH) {
            throw new PlanException(ErrorCode.BAD_REQUEST, "密码长度需在 6–64 位之间");
        }
        UserEntity entity = userService.getOne(
                Wrappers.<UserEntity>lambdaQuery().eq(UserEntity::getUsername, name), false);
        if (entity == null) {
            entity = new UserEntity();
            entity.setUsername(name);
            entity.setPassword(passwordHasher.encode(password));
            entity.setEnabled(true);
            entity.setCreatedAt(LocalDateTime.now());
            userService.save(entity);
            log.info("首次登录自动注册: userId={}, username={}", entity.getId(), name);
        } else if (!Boolean.TRUE.equals(entity.getEnabled())) {
            throw new PlanException(ErrorCode.BAD_REQUEST, "账号已被禁用");
        } else if (!passwordHasher.matches(password, entity.getPassword())) {
            throw new PlanException(ErrorCode.BAD_REQUEST, "用户名或密码错误");
        }
        String token = UUID.randomUUID().toString().replace("-", "");
        SessionUser session = new SessionUser(entity.getId(), entity.getUsername());
        boolean evicted = sessions.entrySet().removeIf(entry -> entry.getValue().userId().equals(session.userId()));
        if (evicted) {
            log.info("同一用户重复登录，旧令牌已失效: userId={}", session.userId());
        }
        sessions.put(token, session);
        log.info("登录成功: userId={}, username={}, 当前在线令牌数={}", session.userId(), session.username(), sessions.size());
        return new LoginResult(token, session.userId(), session.username());
    }

    /**
     * 退出登录：使令牌失效。
     *
     * @param token 令牌（可为 null，null 时忽略）
     */
    @Override
    public void logout(String token) {
        if (token != null) {
            sessions.remove(token);
            log.info("退出登录，剩余在线令牌数={}", sessions.size());
        }
    }

    /**
     * 校验令牌并返回会话用户。
     *
     * @param token 令牌（可为 null）
     * @return 会话用户；令牌无效时返回 {@link Optional#empty()}
     */
    @Override
    public Optional<SessionUser> resolve(String token) {
        return token == null ? Optional.empty() : Optional.ofNullable(sessions.get(token));
    }
}
