package com.demo.travel.common;

/**
 * 统一响应包装。
 *
 * @param code    业务码（成功为 OK，失败为错误码）
 * @param result  业务数据
 * @param message 提示信息
 * @param <T>     业务数据类型
 */
public record ApiResponse<T>(String code, T result, String message) {

    /** 成功业务码。 */
    private static final String CODE_OK = "OK";

    /**
     * 构建成功响应。
     *
     * @param result 业务数据
     * @param <T>    业务数据类型
     * @return 成功响应
     */
    public static <T> ApiResponse<T> success(T result) {
        return new ApiResponse<>(CODE_OK, result, "success");
    }

    /**
     * 构建错误响应。
     *
     * @param code    业务错误码
     * @param message 错误提示
     * @param <T>     业务数据类型
     * @return 错误响应
     */
    public static <T> ApiResponse<T> error(String code, String message) {
        return new ApiResponse<>(code, null, message);
    }
}
