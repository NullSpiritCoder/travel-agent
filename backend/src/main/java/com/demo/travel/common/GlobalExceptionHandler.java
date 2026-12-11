package com.demo.travel.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 全局异常处理：参数错误返回 400，未捕获异常返回 417（code=INTERNAL_ERROR），业务异常返回 200 + 错误码。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 请求体 JSON 解析失败。
     *
     * @param e 解析异常
     * @return 统一错误响应（HTTP 400）
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleUnreadable(HttpMessageNotReadableException e) {
        log.warn("请求体解析失败: {}", e.getMessage());
        return ApiResponse.error(ErrorCode.BAD_REQUEST.code(), "请求参数格式错误");
    }

    /**
     * 路径 / 查询参数类型不匹配。
     *
     * @param e 类型不匹配异常
     * @return 统一错误响应（HTTP 400）
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        log.warn("请求参数类型不匹配: name={}, value={}", e.getName(), e.getValue());
        return ApiResponse.error(ErrorCode.BAD_REQUEST.code(), "请求参数格式错误：" + e.getName());
    }

    /**
     * 业务异常（业务失败不改变 HTTP 状态，前端按 message 展示）。
     *
     * @param e 规划业务异常
     * @return 统一错误响应（HTTP 200 + 业务错误码）
     */
    @ExceptionHandler(PlanException.class)
    public ApiResponse<Void> handlePlan(PlanException e) {
        log.warn("业务处理失败: code={}, message={}", e.errorCode().code(), e.getMessage());
        return ApiResponse.error(e.errorCode().code(), e.getMessage());
    }

    /**
     * 未捕获异常兜底。
     *
     * @param e 异常
     * @return 统一错误响应（HTTP 417）
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.EXPECTATION_FAILED)
    public ApiResponse<Void> handleUnexpected(Exception e) {
        log.error("未捕获异常", e);
        return ApiResponse.error(ErrorCode.INTERNAL_ERROR.code(), "服务异常，请稍后重试");
    }
}
