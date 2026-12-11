package com.demo.travel.provider;

/**
 * 天气服务重试后仍不可用时抛出的运行时异常。
 */
public class WeatherUnavailableException extends RuntimeException {

    /**
     * @param message 错误说明
     * @param cause   最后一次调用失败原因
     */
    public WeatherUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
