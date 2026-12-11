package com.demo.travel.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * 和风天气 HTTP 客户端配置。
 */
@Configuration
@EnableConfigurationProperties(WeatherProperties.class)
public class WeatherConfig {

    /**
     * 构建带基础地址与超时配置（默认 3 秒）的和风天气 RestClient。
     *
     * @param properties 和风天气配置
     * @return 和风天气 RestClient
     */
    @Bean
    public RestClient qweatherRestClient(WeatherProperties properties) {
        Duration timeout = Duration.ofMillis(properties.timeoutMs());
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(timeout).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(timeout);
        return RestClient.builder()
                .baseUrl(properties.host())
                .requestFactory(factory)
                .build();
    }
}
