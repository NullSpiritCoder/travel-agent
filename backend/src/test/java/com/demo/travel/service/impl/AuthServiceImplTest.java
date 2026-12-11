package com.demo.travel.service.impl;

import com.demo.travel.common.PlanException;
import com.demo.travel.entity.UserEntity;
import com.demo.travel.security.PasswordHasher;
import com.demo.travel.service.AuthService;
import com.demo.travel.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AuthServiceImpl 单元测试：mock 用户业务，覆盖登录即注册、密码校验、禁用账号、令牌签发与退出。
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    /** mock 用户业务。 */
    @Mock
    private UserService userService;

    /** 真实密码哈希工具（轻量，便于校验落库值）。 */
    private final PasswordHasher passwordHasher = new PasswordHasher();

    /** 被测认证服务。 */
    private AuthService authService;

    /**
     * 构建被测实例。
     */
    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(userService, passwordHasher);
    }

    /**
     * 构造已存在的启用用户（密码为指定明文哈希后）。
     *
     * @param rawPassword 明文密码
     * @return 用户实体
     */
    private UserEntity existingUser(String rawPassword) {
        UserEntity entity = new UserEntity();
        entity.setId(7L);
        entity.setUsername("小明");
        entity.setPassword(passwordHasher.encode(rawPassword));
        entity.setEnabled(true);
        return entity;
    }

    /**
     * 首次登录自动注册：密码加盐哈希落库并签发可用令牌。
     */
    @Test
    void firstLoginAutoRegistersAndIssuesToken() {
        when(userService.getOne(any(), eq(false))).thenReturn(null);
        when(userService.save(any(UserEntity.class))).thenAnswer(invocation -> {
            UserEntity entity = invocation.getArgument(0);
            entity.setId(42L);
            return true;
        });

        AuthService.LoginResult result = authService.login("  小明  ", "secret123");

        assertEquals(42L, result.userId());
        assertEquals("小明", result.username());
        assertFalse(result.token().isBlank());
        AuthService.SessionUser session = authService.resolve(result.token()).orElseThrow();
        assertEquals(42L, session.userId());

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userService).save(captor.capture());
        assertTrue(captor.getValue().getPassword().startsWith("pbkdf2$"));
        assertNotEquals("secret123", captor.getValue().getPassword());
    }

    /**
     * 已存在用户密码正确时登录成功且不重复建号。
     */
    @Test
    void existingUserWithCorrectPasswordLogsIn() {
        when(userService.getOne(any(), eq(false))).thenReturn(existingUser("secret123"));

        AuthService.LoginResult result = authService.login("小明", "secret123");

        assertEquals(7L, result.userId());
        verify(userService, never()).save(any());
    }

    /**
     * 已存在用户密码错误时拒绝登录。
     */
    @Test
    void existingUserWithWrongPasswordIsRejected() {
        when(userService.getOne(any(), eq(false))).thenReturn(existingUser("secret123"));

        assertThrows(PlanException.class, () -> authService.login("小明", "wrong123"));
    }

    /**
     * 禁用账号拒绝登录。
     */
    @Test
    void disabledUserIsRejected() {
        UserEntity entity = existingUser("secret123");
        entity.setEnabled(false);
        when(userService.getOne(any(), eq(false))).thenReturn(entity);

        assertThrows(PlanException.class, () -> authService.login("小明", "secret123"));
    }

    /**
     * 退出后令牌立即失效。
     */
    @Test
    void logoutInvalidatesToken() {
        when(userService.getOne(any(), eq(false))).thenReturn(existingUser("secret123"));
        AuthService.LoginResult result = authService.login("小明", "secret123");

        authService.logout(result.token());

        assertTrue(authService.resolve(result.token()).isEmpty());
    }

    /**
     * 同一用户重复登录：旧令牌失效，仅新令牌可用（单端登录）。
     */
    @Test
    void reloginInvalidatesPreviousToken() {
        when(userService.getOne(any(), eq(false))).thenReturn(existingUser("secret123"));

        AuthService.LoginResult first = authService.login("小明", "secret123");
        AuthService.LoginResult second = authService.login("小明", "secret123");

        assertNotEquals(first.token(), second.token());
        assertTrue(authService.resolve(first.token()).isEmpty());
        assertEquals(7L, authService.resolve(second.token()).orElseThrow().userId());
    }

    /**
     * 空白用户名与过短密码直接拒绝，不查库。
     */
    @Test
    void blankUsernameOrShortPasswordRejected() {
        assertThrows(PlanException.class, () -> authService.login("   ", "secret123"));
        assertThrows(PlanException.class, () -> authService.login("小明", "123"));
        verify(userService, never()).getOne(any(), eq(false));
    }
}
