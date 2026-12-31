package com.aic4j;

import java.util.Map;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 独立 AI 中台启动入口。 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.aic4j.mapper")
public class AiCenterApplication {
    /**
     * 以公开的环境变量模板提供默认值，随后加载部署环境提供的 application 配置。
     * <p>
     * IDE 可读取本地配置。交付包不携带开发机口令，运维可用标准 Spring 参数覆盖配置来源。
     *
     * @param args 命令行启动参数，由 Spring Boot 解析
     */
    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(AiCenterApplication.class);
        // 只设置最低优先级的默认值，继续支持显式指定 SPRING_CONFIG_NAME。
        application.setDefaultProperties(Map.of("spring.config.name", "application-example,application"));
        application.run(args);
    }
}
