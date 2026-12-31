package com.aic4j.config;

import com.aic4j.entity.Tenant;
import com.aic4j.mapper.TenantMapper;
import com.aic4j.security.TenantContext;
import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.RagImportService;
import com.aic4j.service.MemoryManagementService;
import com.aic4j.service.MemorySemanticService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 分租户调度知识和记忆后台任务。
 * <p>
 * 调度线程不携带登录会话。每次调用只绑定一个租户，异常退出时也要释放线程上下文，
 * 防止下一个任务沿用前一个租户的数据访问范围。
 */
@Component
public class TenantScheduledJobs {
    private static final Logger LOG = LoggerFactory.getLogger(TenantScheduledJobs.class);
    private static final long PLATFORM_SCOPE = 0L;

    private final TenantMapper tenants;
    private final KnowledgeManagementService knowledge;
    private final RagImportService imports;
    private final MemoryManagementService memory;
    private final MemorySemanticService semantic;

    /**
     * 保留原来的日志标识，避免改包后现有告警无法匹配。
     */
    private enum Job {
        KNOWLEDGE("knowledge"), IMPORT("import"), MEMORY("memory"), SEMANTIC("semantic");

        private final String logName;

        /** @param logName 调度失败日志中的任务类型 */
        Job(String logName) {
            this.logName = logName;
        }
    }

    /**
     * 四个任务各走服务接口，共用相同的租户范围和失败处理策略。
     *
     * @param tenants 筛选启用的租户
     * @param knowledge 知识索引任务
     * @param memory 长期记忆抽取任务
     * @param semantic 长期记忆向量任务
     * @param imports 文件解析及导入任务
     */
    public TenantScheduledJobs(TenantMapper tenants, KnowledgeManagementService knowledge,
            MemoryManagementService memory, MemorySemanticService semantic, RagImportService imports) {
        this.tenants = tenants;
        this.knowledge = knowledge;
        this.memory = memory;
        this.semantic = semantic;
        this.imports = imports;
    }

    /** 处理解析完成后已入队的知识索引。 */
    @Scheduled(fixedDelay = 4000)
    public void knowledge() {
        run(Job.KNOWLEDGE);
    }

    /** 文件解析独立调度，大文件建立索引时仍可接收其他文件。 */
    @Scheduled(fixedDelay = 4000)
    public void parseDocuments() {
        run(Job.IMPORT);
    }

    /** 按实体处理图对话提交的长期记忆。 */
    @Scheduled(fixedDelay = 3000)
    public void memory() {
        run(Job.MEMORY);
    }

    /** 定期补齐尚未向量化的记忆。 */
    @Scheduled(fixedDelay = 12000)
    public void semantic() {
        run(Job.SEMANTIC);
    }

    /**
     * 延续平台历史数据和启用租户的处理顺序。单个租户异常只记录类型，后续租户继续执行。
     *
     * @param job 当前调度入口指定的任务
     */
    private void run(Job job) {
        List<Long> scopes = new ArrayList<>();
        scopes.add(PLATFORM_SCOPE);
        for (Tenant tenant : tenants.selectList(new QueryWrapper<Tenant>().eq("enabled", true))) {
            scopes.add(tenant.id);
        }

        for (Long scope : scopes) {
            try {
                TenantContext.set(scope);
                switch (job) {
                    case KNOWLEDGE:
                        knowledge.processIndexTasks();
                        break;
                    case IMPORT:
                        imports.processTasks();
                        break;
                    case MEMORY:
                        memory.processTasks();
                        break;
                    case SEMANTIC:
                        semantic.indexMemories();
                        break;
                    default:
                        throw new IllegalStateException("未登记的后台任务");
                }
            } catch (Exception error) {
                LOG.warn("租户后台任务执行失败：tenant={}, type={}, error={}",
                        scope, job.logName, error.getClass().getSimpleName());
            } finally {
                TenantContext.clear();
            }
        }
    }
}
