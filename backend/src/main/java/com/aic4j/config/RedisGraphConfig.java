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

/**
 * 图检查点 Redis 配置：创建 Redisson 客户端、独立的键命名策略和 LangGraph4j RedisSaver。
 * 配置只选择现有 Redis 地址与数据库，不执行容器管理或数据清理。
 */
@Configuration
public class RedisGraphConfig {
    /**
     * 创建单节点 Redisson 客户端；只有配置了非空密码时才设置认证密码。
     * Spring 容器销毁该 Bean 时调用 shutdown 关闭客户端。
     *
     * @param host Redis 服务地址
     * @param port Redis 服务端口
     * @param password Redis 密码；空值表示不设置密码
     * @param database Redis 数据库编号
     * @return 应用连接配置后的 Redisson 客户端
     */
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
                        // 按并发实际需求扩容。空闲实例不必常驻 24 条连接，池容量仍沿用原上限。
                        .setConnectionMinimumIdleSize(2)
                        .setDatabase(database);
        // 未配置密码时跳过认证字段，兼容没有密码的本地 Redis。
        if (password != null && !password.isBlank()) {
            server.setPassword(password);
        }
        return Redisson.create(config);
    }

    /**
     * 创建图检查点的键命名策略，在框架默认键前增加项目前缀。
     *
     * @return 使用 aic4j: 前缀的命名策略
     */
    @Bean
    public KeyNamingStrategy graphKeys() {
        return new ProjectKeys();
    }

    /**
     * 保留原始 RedisSaver，供显式清理以及兼容已存在的无期限记录。
     * 普通、调试、百炼兼容图都经过 RetainedRedisSaver 才写入新会话，
     * 由其按入口设置期限，避免把普通会话的七天保留期误用于其他入口。
     *
     * @param client 已配置的 Redisson 客户端
     * @param graphKeys 图检查点键命名策略
     * @return 沿用旧键名并保留原始清理能力的 Redis 检查点保存器
     */
    @Bean
    public RedisSaver redisSaver(RedissonClient client, KeyNamingStrategy graphKeys) {
        return RedisSaver.builder().redissonClient(client).keyNamingStrategy(graphKeys).build();
    }

    /**
     * 检查点键命名适配器：委托框架默认策略生成键，再统一添加 aic4j: 前缀。
     */
    static class ProjectKeys implements KeyNamingStrategy {
        private final DefaultKeyNamingStrategy delegate = new DefaultKeyNamingStrategy();

        /**
         * 生成带项目前缀的线程键。
         *
         * @param id 框架传入的线程标识
         * @return 添加 aic4j: 前缀后的默认线程键
         */
        public String threadKey(String id) {
            return "aic4j:" + delegate.threadKey(id);
        }

        /**
         * 生成带项目前缀的线程名称映射键。
         *
         * @param id 框架传入的线程标识
         * @return 添加 aic4j: 前缀后的默认线程名称键
         */
        public String threadNameKey(String id) {
            return "aic4j:" + delegate.threadNameKey(id);
        }

        /**
         * 生成带项目前缀的单个检查点键。
         *
         * @param id 框架传入的检查点标识
         * @return 添加 aic4j: 前缀后的默认检查点键
         */
        public String checkpointKey(String id) {
            return "aic4j:" + delegate.checkpointKey(id);
        }

        /**
         * 生成带项目前缀的检查点集合键。
         *
         * @param id 框架传入的线程标识
         * @return 添加 aic4j: 前缀后的默认检查点集合键
         */
        public String checkpointsKey(String id) {
            return "aic4j:" + delegate.checkpointsKey(id);
        }

        /**
         * 取得框架键前缀并添加项目标识。
         *
         * @return 项目前缀与框架默认前缀的组合
         */
        public String keyPrefix() {
            return "aic4j:" + delegate.keyPrefix();
        }
    }
}
