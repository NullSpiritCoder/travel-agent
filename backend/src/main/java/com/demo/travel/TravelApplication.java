package com.demo.travel;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * 旅游规划 Agent 应用启动类。
 */
@SpringBootApplication
@EnableTransactionManagement
public class TravelApplication {

    /**
     * 应用入口。
     *
     * @param args 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(TravelApplication.class, args);
    }
}
