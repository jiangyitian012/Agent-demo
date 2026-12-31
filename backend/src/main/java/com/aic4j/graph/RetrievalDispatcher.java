package com.aic4j.graph;

import com.aic4j.model.ModelCallContext;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.security.TenantContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 在固定容量的工作池里运行知识和记忆分支。每个任务只接收自己的参数、租户身份和知识标签快照。
 * <p>不传播父线程的流式接收器、附件和工具参数，分支退出后清理全部线程上下文。
 */
final class RetrievalDispatcher {
    /** 限制同时访问数据库和模型的任务数，排队达到上限时明确报告 BUSY。 */
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(
            6, 6, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(24), new WorkerFactory());

    /** 允许空闲核心线程回收，不为未使用并行检索的实例长期保留线程。 */
    RetrievalDispatcher() {
        workers.allowCoreThreadTimeOut(true);
    }

    /** 可追踪的线程名称便于定位慢查询，关闭应用时由 ContextNode 主动停止工作池。 */
    private static final class WorkerFactory implements ThreadFactory {
        private final AtomicInteger sequence = new AtomicInteger();

        /**
         * 为独立检索任务创建工作线程，防止单元测试中空闲线程延长进程寿命。
         * @param runnable 由线程池管理的工作循环
         * @return 带有检索序号的守护线程
         */
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "aic4j-recall-" + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }

    /**
     * 一个分支独占的结果对象，任务结束才移交给主线程合并。
     * 候选资料保存在 items 中，分支诊断信息、用量和时间线分开保留。
     */
    static final class Result {
        final String branch;
        final long startedAt;
        long finishedAt;
        List<?> items = List.of();
        Object detail = Map.of();
        final Map<String, Object> status = new LinkedHashMap<String, Object>();
        Map<String, Object> usage = Map.of();

        /**
         * 创建新的结果，时钟使用毫秒时间戳以便前端对齐两个分支。
         * @param branch knowledge 或 memory
         * @param startedAt 实际开始运行的时间，未能启动时使用提交时间
         */
        Result(String branch, long startedAt) {
            this.branch = branch;
            this.startedAt = startedAt;
        }

        /**
         * 创建独立失败结果，超时后即使慢线程迟到也不能覆盖本轮证据。
         * @param code 本次失败分类
         * @param message 可展示给用户的原因，不包含数据库或模型异常原文
         * @return 没有命中项的结果对象
         */
        Result failed(String code, String message) {
            finishedAt = System.currentTimeMillis();
            status.put(branch + "Status", code);
            status.put(branch + "Reason", message);
            detail = Map.of("status", code, "reason", message);
            return this;
        }

        /**
         * 生成单个时间段，只包含状态和命中数量，避免重复存储证据。
         * @param attempt 1 为初次读取，2 为观察节点批准的补查
         * @return 前端绘制时间线所需的字段
         */
        Map<String, Object> trace(int attempt) {
            return Map.of("branch", branch, "attempt", attempt, "startedAt", startedAt,
                    "finishedAt", finishedAt, "latencyMs", Math.max(0, finishedAt - startedAt),
                    "status", status.getOrDefault(branch + "Status", "FAILED"), "hitCount", items.size(),
                    "usage", usage);
        }
    }

    /**
     * 保存每次请求的截止时间及不可变身份。排队耗时也计入总等待时间。
     * @param tenant 当前租户，必须由服务端已认证上下文产生
     * @param actor 管理端身份，第三方调用时为空
     * @param knowledgeId 当前智能体绑定的库
     * @param tags 兼容接口要求的标签交集，已复制内外两层列表
     * @param agentId 已经校验过的智能体标识
     * @param modelVersion 当前对话模型版本，用于阻止检索中途切换路由
     * @param deadline 以 System.nanoTime 计量的统一截止时间
     */
    record Scope(long tenant, ConsoleIdentity actor, long knowledgeId, List<List<String>> tags, long agentId, String modelVersion, long deadline) {
        /**
         * 冻结主线程的访问范围，防止同一线程池被多租户并发复用时发生范围串用。
         * @param knowledgeId 仅复制本轮实际相关知识库的标签
         * @param timeoutMs 本轮检索最大耗时
         * @return 只读调用范围
         */
        static Scope capture(long knowledgeId, long timeoutMs) {
            List<List<String>> frozen = new ArrayList<List<String>>();
            List<List<String>> source = ModelCallContext.knowledgeTagGroups(knowledgeId);
            if (source != null) for (List<String> group : source) frozen.add(List.copyOf(group));
            return new Scope(TenantContext.require(), ConsoleContext.optional(), knowledgeId,
                    List.copyOf(frozen), ModelCallContext.agentId(), ModelCallContext.modelVersion(), System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs));
        }
    }

    /**
     * 先提交所有独立分支，随后主线程按固定顺序收集结果，任务间不共享 AgentState。
     * @param scope 已经通过认证的只读上下文
     * @param branch 当前任务所属资源
     * @param operation 只执行本分支的读取逻辑
     * @return 可独立等待或取消的任务，工作池满时返回空值
     */
    Future<Result> submit(Scope scope, String branch, Callable<Result> operation) {
        try {
            return workers.submit(new Callable<Result>() {
                /** 安装访问范围，调用真实服务并采集本线程用量，即使失败也释放上下文。 */
                public Result call() throws Exception {
                    if (System.nanoTime() >= scope.deadline()) throw new TimeoutException();
                    TenantContext.set(scope.tenant());
                    ConsoleContext.clear();
                    if (scope.actor() != null) ConsoleContext.set(scope.actor());
                    try (ModelCallContext calls = ModelCallContext.open(null, null, null, false)) {
                        ModelCallContext.bindAgent(scope.agentId());
                        ModelCallContext.bindModelVersion(scope.modelVersion());
                        if ("knowledge".equals(branch) && !scope.tags().isEmpty())
                            calls.setKnowledgeTagGroups(Map.of(scope.knowledgeId(), scope.tags()));
                        Result result = operation.call();
                        result.usage = calls.usage();
                        return result;
                    } finally {
                        ConsoleContext.clear();
                        TenantContext.clear();
                    }
                }
            });
        } catch (RejectedExecutionException saturated) {
            return null;
        }
    }

    /**
     * 在共享截止时间内等待单个分支。另一个分支已经成功时，超时只影响当前资源。
     * @param scope 本次检索时限
     * @param task 已提交的分支
     * @param branch 资源名称
     * @param start 提交时间
     * @return 成功、超时、队列拥堵或失败状态
     * @throws SecurityException 访问被撤销时立即中断，不降级为扩大检索范围
     */
    Result await(Scope scope, Future<Result> task, String branch, long start) {
        Result failure = new Result(branch, start);
        if (task == null) return failure.failed("BUSY", "检索队列已满，请稍后重试");
        try {
            Result result = task.get(Math.max(0L, scope.deadline() - System.nanoTime()), TimeUnit.NANOSECONDS);
            ModelCallContext.mergeBranchUsage(result.usage);
            return result;
        } catch (InterruptedException interrupted) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("检索请求已中止", interrupted);
        } catch (TimeoutException timedOut) {
            task.cancel(true);
            return failure.failed("TIMEOUT", "检索超时，未获得可用结果");
        } catch (ExecutionException error) {
            if (error.getCause() instanceof SecurityException denied) throw denied;
            if (error.getCause() instanceof Error fatal) throw fatal;
            if (error.getCause() instanceof TimeoutException) return failure.failed("TIMEOUT", "检索排队超时");
            return failure.failed("FAILED", "检索服务暂不可用");
        }
    }

    /** 停止接收新的检索任务，并尝试中断正在等待的调用。 */
    void close() {
        workers.shutdownNow();
    }
}
