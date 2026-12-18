package com.aic4j;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 独立 AI 中台启动入口。 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.aic4j.mapper")
public class AiCenterApplication {
    public static void main(String[] args) {
        SpringApplication.run(AiCenterApplication.class, args);
    }
}
