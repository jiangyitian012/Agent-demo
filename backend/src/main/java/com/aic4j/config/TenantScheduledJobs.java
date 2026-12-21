package com.aic4j.config;

import com.aic4j.entity.Tenant;
import com.aic4j.mapper.TenantMapper;
import com.aic4j.security.TenantContext;
import com.aic4j.service.impl.KnowledgeManagementServiceImpl;
import com.aic4j.service.impl.MemoryManagementServiceImpl;
import com.aic4j.service.impl.MemorySemanticServiceImpl;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 定时任务逐个建立可信租户上下文，异常后清理线程状态。 */
@Component
public class TenantScheduledJobs {
    private static final Logger LOG = LoggerFactory.getLogger(TenantScheduledJobs.class);
    private final TenantMapper tenants;
    private final KnowledgeManagementServiceImpl knowledge;
    private final MemoryManagementServiceImpl memory;
    private final MemorySemanticServiceImpl semantic;

    public TenantScheduledJobs(TenantMapper tenants, KnowledgeManagementServiceImpl knowledge,
            MemoryManagementServiceImpl memory, MemorySemanticServiceImpl semantic) {
        this.tenants = tenants; this.knowledge = knowledge; this.memory = memory; this.semantic = semantic;
    }
    @Scheduled(fixedDelay = 4000) public void knowledge() { run("knowledge"); }
    @Scheduled(fixedDelay = 3000) public void memory() { run("memory"); }
    @Scheduled(fixedDelay = 12000) public void semantic() { run("semantic"); }

    private void run(String type) {
        List<Long> scopes = new ArrayList<Long>(); scopes.add(0L);
        for (Tenant tenant : tenants.selectList(new QueryWrapper<Tenant>().eq("enabled", true))) scopes.add(tenant.id);
        for (Long scope : scopes) {
            TenantContext.set(scope);
            try {
                if ("knowledge".equals(type)) knowledge.processIndexTasks();
                else if ("memory".equals(type)) memory.processTasks();
                else semantic.indexMemories();
            } catch (Exception error) {
                LOG.warn("租户后台任务执行失败：tenant={}, type={}, error={}", scope, type, error.getClass().getSimpleName());
            } finally { TenantContext.clear(); }
        }
    }
}
