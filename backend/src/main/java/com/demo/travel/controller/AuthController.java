package com.demo.travel.controller;

import com.demo.travel.common.ApiResponse;
import com.demo.travel.common.ErrorCode;
import com.demo.travel.common.PlanException;
import com.demo.travel.config.AuthInterceptor;
import com.demo.travel.dto.LoginRequest;
import com.demo.travel.service.AuthService;
import com.demo.travel.service.AuthService.LoginResult;
import com.demo.travel.service.AuthService.SessionUser;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口：登录（首次登录自动注册）、退出登录、校验当前令牌。
 */
@Slf4j
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    /** 认证业务。 */
    private final AuthService authService;

    /**
     * 登录：用户名不存在时自动注册。
     *
     * @param request 登录请求
     * @return 统一包装的登录结果（令牌 + 用户信息）
     */
    @PostMapping("/login")
    public ApiResponse<LoginResult> login(@RequestBody LoginRequest request) {
        String username = request == null ? null : request.username();
        log.info("登录 入参: username={}", username);
        LoginResult result = authService.login(username, request == null ? null : request.password());
        log.info("登录 出参: userId={}, username={}", result.userId(), result.username());
        return ApiResponse.success(result);
    }

    /**
     * 退出登录：使当前令牌失效。
     *
     * @param request HTTP 请求（取 Authorization 头）
     * @return 统一包装的空结果
     */
    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletRequest request) {
        authService.logout(AuthInterceptor.extractToken(request));
        return ApiResponse.success(null);
    }

    /**
     * 校验当前令牌并返回用户信息。
     *
     * @param request HTTP 请求（取 Authorization 头）
     * @return 统一包装的会话用户
     */
    @GetMapping("/me")
    public ApiResponse<SessionUser> me(HttpServletRequest request) {
        SessionUser user = authService.resolve(AuthInterceptor.extractToken(request))
                .orElseThrow(() -> new PlanException(ErrorCode.UNAUTHORIZED, "登录已过期"));
        return ApiResponse.success(user);
    }
}
