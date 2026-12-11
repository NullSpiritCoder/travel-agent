package com.demo.travel.common;

/**
 * 业务错误码。
 */
public enum ErrorCode {

    /** 规划失败（输入引导、无景点、LLM 不可用等统一使用）。 */
    PLAN_FAILED("PLAN_FAILED", "规划失败"),

    /** 请求参数错误（HTTP 400）。 */
    BAD_REQUEST("BAD_REQUEST", "请求参数错误"),

    /** 未登录或登录已过期（HTTP 401）。 */
    UNAUTHORIZED("UNAUTHORIZED", "未登录或登录已过期"),

    /** 后端未捕获异常（HTTP 417）。 */
    INTERNAL_ERROR("INTERNAL_ERROR", "服务异常");

    /** 错误码字符串（随响应返回）。 */
    private final String code;

    /** 错误码默认说明。 */
    private final String message;

    /**
     * 构造错误码。
     *
     * @param code    错误码字符串
     * @param message 默认说明
     */
    ErrorCode(String code, String message) {
        this.code = code;
        this.message = message;
    }

    /**
     * 获取错误码字符串。
     *
     * @return 错误码字符串
     */
    public String code() {
        return code;
    }

    /**
     * 获取默认说明。
     *
     * @return 默认说明
     */
    public String message() {
        return message;
    }
}
