package com.aic4j.config;

import org.bsc.langgraph4j.checkpoint.DefaultKeyNamingStrategy;
import org.bsc.langgraph4j.checkpoint.KeyNamingStrategy;
import org.bsc.langgraph4j.checkpoint.RedisSaver;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 检查点与已有 Redis 共享连接，使用独立键前缀。 */
@Configuration
public class RedisGraphConfig {
    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient(
            @Value("${app.redis.host}") String host,
            @Value("${app.redis.port}") int port,
            @Value("${app.redis.password}") String password,
            @Value("${app.redis.database}") int database) {
        Config config = new Config();
        SingleServerConfig server =
                config.useSingleServer()
                        .setAddress("redis://" + host + ":" + port)
                        .setDatabase(database);
        if (password != null && !password.isBlank()) {
            server.setPassword(password);
        }
        return Redisson.create(config);
    }

    @Bean
    public KeyNamingStrategy graphKeys() {
        return new ProjectKeys();
    }

    @Bean
    public RedisSaver redisSaver(RedissonClient client, KeyNamingStrategy graphKeys) {
        return RedisSaver.builder().redissonClient(client).keyNamingStrategy(graphKeys).build();
    }

    /** 统一增加项目前缀，避免混用其他系统的检查点。 */
    static class ProjectKeys implements KeyNamingStrategy {
        private final DefaultKeyNamingStrategy delegate = new DefaultKeyNamingStrategy();

        public String threadKey(String id) {
            return "aic4j:" + delegate.threadKey(id);
        }

        public String threadNameKey(String id) {
            return "aic4j:" + delegate.threadNameKey(id);
        }

        public String checkpointKey(String id) {
            return "aic4j:" + delegate.checkpointKey(id);
        }

        public String checkpointsKey(String id) {
            return "aic4j:" + delegate.checkpointsKey(id);
        }

        public String keyPrefix() {
            return "aic4j:" + delegate.keyPrefix();
        }
    }
}
