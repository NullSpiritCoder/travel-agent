package com.demo.travel.common;

/**
 * 规划业务异常，携带业务错误码。
 */
public class PlanException extends RuntimeException {

    /** 业务错误码。 */
    private final ErrorCode errorCode;

    /**
     * 构造规划异常。
     *
     * @param errorCode 业务错误码
     * @param message   面向用户的提示文案
     */
    public PlanException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /**
     * 构建 PLAN_FAILED 异常。
     *
     * @param message 面向用户的提示文案
     * @return 规划异常
     */
    public static PlanException planFailed(String message) {
        return new PlanException(ErrorCode.PLAN_FAILED, message);
    }

    /**
     * 获取业务错误码。
     *
     * @return 业务错误码
     */
    public ErrorCode errorCode() {
        return errorCode;
    }
}
