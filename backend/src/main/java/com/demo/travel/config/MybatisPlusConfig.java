package com.demo.travel.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 配置类，负责扫描 Mapper 接口。
 */
@Configuration
@MapperScan("com.demo.travel.mapper")
public class MybatisPlusConfig {
}
