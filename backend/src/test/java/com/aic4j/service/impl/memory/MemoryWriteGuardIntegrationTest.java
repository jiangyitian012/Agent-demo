package com.aic4j.service.impl.memory;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.service.MemoryConflictException;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 在隔离 MySQL、Redis 环境中使用两个线程和两条独立连接。
 * <p>
 * 验证方法返回后数据库事务仍未提交时的互斥。测试不新增记忆，也不修改租户的任何业务记录。
 */
@EnabledIfEnvironmentVariable(named="AIC4J_IT_DB", matches="jdbc:mysql://127\\.0\\.0\\.1:3307/aic4j_it_[a-f0-9]{16}.*")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.NONE,
        properties={"spring.datasource.url=${AIC4J_IT_DB}", "app.security.master-key-file=${AIC4J_IT_KEY}"})
class MemoryWriteGuardIntegrationTest {
    @MockBean private TaskScheduler scheduler;
    @Autowired private TransactionTemplate transactions;
    @Autowired private MemoryWriteGuard writes;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final String entity = "memory-test-" + UUID.randomUUID();

    /** 不保留测试线程，意外失败也必须释放线程资源。 */
    @AfterEach void stop() { worker.shutdownNow(); }

    /**
     * 在另一事务模拟竞争，只有取得锁且成功提交才算通过。
     * @param tenant 模拟当前可信租户
     * @param library 记忆库编号
     * @param subject 目标实体
     * @return true 表示可立即写入，false 表示同一实体的锁正由其他线程持有
     */
    private boolean competing(final long tenant, final long library, final String subject) {
        Future<Boolean> future = worker.submit(new Callable<Boolean>() {
            @Override public Boolean call() {
                try {
                    return transactions.execute(new TransactionCallback<Boolean>() {
                        @Override public Boolean doInTransaction(TransactionStatus status) {
                            writes.acquire(tenant, library, subject);
                            return true;
                        }
                    });
                } catch (MemoryConflictException conflict) {
                    return false;
                }
            }
        });
        try {
            return future.get(8, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new AssertionError(error);
        } catch (ExecutionException | TimeoutException error) {
            throw new AssertionError(error);
        }
    }

    /** 同库同实体竞争失败。换租户、库或区分大小写与空格的实体时应成功，提交后立即可重入。 */
    @Test void transactionOwnsOnlyOneExactSubjectUntilCommit() {
        transactions.execute(new TransactionCallback<Void>() {
            @Override public Void doInTransaction(TransactionStatus status) {
                writes.acquire(11, 8, entity);
                writes.acquire(11, 8, entity);
                assertTrue(competing(12, 8, entity));
                assertTrue(competing(11, 9, entity));
                assertTrue(competing(11, 8, entity + " "));
                assertTrue(competing(11, 8, entity.toUpperCase(java.util.Locale.ROOT)));
                assertFalse(competing(11, 8, entity));
                return null;
            }
        });
        assertTrue(competing(11, 8, entity));
    }

    /** 回滚不能泄漏实体锁。没有事务时拒绝写入，避免锁早于业务提交释放。 */
    @Test void rollbackReleasesAndMissingTransactionFailsClosed() {
        assertThrows(IllegalStateException.class, new Executable() {
            @Override public void execute() { writes.acquire(11, 9, entity); }
        });
        transactions.execute(new TransactionCallback<Void>() {
            @Override public Void doInTransaction(TransactionStatus status) {
                writes.acquire(11, 9, entity);
                status.setRollbackOnly();
                return null;
            }
        });
        assertTrue(competing(11, 9, entity));
    }
}
