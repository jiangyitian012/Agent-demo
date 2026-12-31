package com.aic4j.service.impl.memory;

import com.aic4j.security.TenantContext;
import com.aic4j.service.MemoryConflictException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import org.mybatis.spring.SqlSessionTemplate;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 同一租户、记忆库和实体的写入互斥，覆盖控制台、第三方、后台任务和历史迁移。
 * <p>
 * 进程内的 synchronized 只能协调同一 JVM。Redisson 让多个实例在同一 Redis 数据库中
 * 竞争同一把锁。持锁期间由客户端自动续期，未取得锁的请求不能降级为无锁写入。
 */
@Component
public class MemoryWriteGuard {
    private final RedissonClient redis;
    private final SqlSessionTemplate sql;

    /**
     * @param redis 与会话检查点共用的 Redisson 客户端
     * @param sql 当前事务对应的 MyBatis 会话，用于清除等待锁之前的一级缓存
     */
    public MemoryWriteGuard(RedissonClient redis, SqlSessionTemplate sql) {
        this.redis = redis;
        this.sql = sql;
    }

    /**
     * 普通写入直接读取已鉴权的租户，调用方无法通过业务参数选择租户。
     * @param library 记忆库主键
     * @param entity 本租户内部实体标识，第三方使用服务端映射结果
     */
    public void acquire(long library, String entity) {
        acquire(TenantContext.require(), library, entity);
    }

    /**
     * 迁移时源和目标分属不同租户，必须分别传入服务端查证的租户编号。
     * <p>
     * 只在事务内使用。事务代理在业务方法返回后才提交，不能在退出代码块时就解锁。
     * 锁超时采用冲突响应，让调用方在刷新状态后重试，不长期占用数据库连接。
     *
     * @param tenant 已核实的租户主键
     * @param library 记忆库主键
     * @param entity 不做大小写或空格归一化的实体标识
     */
    void acquire(long tenant, long library, String entity) {
        if (tenant < 1 || library < 1 || entity == null || entity.isBlank())
            throw new IllegalArgumentException("请提供有效的记忆库和实体");
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive())
            throw new IllegalStateException("记忆写入必须在事务内取得实体锁");
        RLock lock = redis.getLock("aic4j:memory-write:" + tenant + ":" + library + ":" + digest(entity));
        try {
            // 不指定固定租期，避免较慢的证据校验导致正常写入中途解锁。
            if (!lock.tryLock(2, TimeUnit.SECONDS))
                throw new MemoryConflictException("该实体的记忆正在处理，请稍后重试");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new MemoryConflictException("记忆写入等待被中断，请刷新后重试");
        }
        Guard guard = new Guard(lock);
        try {
            TransactionSynchronizationManager.registerSynchronization(guard);
        } catch (RuntimeException failure) {
            lock.unlock();
            throw failure;
        }
        // 已查过的条目可能在等待期间被修改。后续查询须重新读取数据库。
        sql.clearCache();
    }

    /** 锁名不带原始用户标识。摘要仅用于区分实体，不用作访问凭据。 */
    private static String digest(String entity) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(entity.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("无法生成实体锁标识", ex);
        }
    }

    /** 同一事务中的可重入获取逐次配对释放。提交和回滚都会进入 afterCompletion。 */
    private static final class Guard implements TransactionSynchronization {
        private final RLock lock;

        /** 句柄只能由成功取得实体锁的服务创建。 */
        private Guard(RLock lock) { this.lock = lock; }

        /** 持锁资格丢失时终止提交，避免已经过期的持有者覆盖新结果。 */
        @Override public void beforeCommit(boolean readOnly) {
            if (!lock.isHeldByCurrentThread())
                throw new MemoryConflictException("记忆写入锁已失效，本次变更已取消");
        }

        /** 只释放本线程持有的一次锁，禁止强制解除另一个请求的锁。 */
        @Override public void afterCompletion(int status) {
            if (lock.isHeldByCurrentThread()) lock.unlock();
        }
    }
}
