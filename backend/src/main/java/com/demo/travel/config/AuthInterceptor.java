package com.demo.travel.config;

import com.demo.travel.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * 登录拦截器：/api/** 除登录接口外均需携带 Authorization: Bearer 令牌；校验通过后把 userId 放入请求属性。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    /** 请求属性名：已登录用户 ID（控制器通过 request.getAttribute 读取）。 */
    public static final String ATTR_USER_ID = "authUserId";

    /** 令牌请求头前缀。 */
    private static final String BEARER_PREFIX = "Bearer ";

    /** 认证业务。 */
    private final AuthService authService;

    /**
     * 校验令牌；未登录时直接返回 401 JSON（code=UNAUTHORIZED），不放行。
     *
     * @param request  HTTP 请求
     * @param response HTTP 响应
     * @param handler  处理器
     * @return 是否放行
     * @throws IOException 写响应体失败
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }
        Long userId = authService.resolve(extractToken(request))
                .map(AuthService.SessionUser::userId).orElse(null);
        if (userId == null) {
            log.warn("未登录访问: {} {}", request.getMethod(), request.getRequestURI());
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":\"UNAUTHORIZED\",\"message\":\"请先登录\"}");
            return false;
        }
        request.setAttribute(ATTR_USER_ID, userId);
        return true;
    }

    /**
     * 从请求头解析 Bearer 令牌。
     *
     * @param request HTTP 请求
     * @return 令牌；缺失或格式非法时返回 null
     */
    public static String extractToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null) {
            return null;
        }
        String value = header.strip();
        if (!value.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return null;
        }
        String token = value.substring(BEARER_PREFIX.length()).strip();
        return token.isEmpty() ? null : token;
    }
}
