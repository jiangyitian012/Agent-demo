package com.aic4j.config;

import com.aic4j.entity.Tenant;
import com.aic4j.mapper.TenantMapper;
import com.aic4j.security.TenantContext;
import com.aic4j.service.impl.knowledge.KnowledgeManagementServiceImpl;
import com.aic4j.service.RagImportService;
import com.aic4j.service.impl.memory.MemoryManagementServiceImpl;
import com.aic4j.service.impl.memory.MemorySemanticServiceImpl;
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
    private final RagImportService imports;
    private final MemoryManagementServiceImpl memory;
    private final MemorySemanticServiceImpl semantic;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param tenants 租户主数据，停用时保留原有数据对应的数据访问接口。
     * @param knowledge 知识库文档、索引与召回管理实现。
     * @param memory 长期记忆管理、召回与抽取任务实现。
     * @param semantic 长期记忆向量索引与相关性排序实现。
     * @param imports 自动文件导入任务服务。
     */
    public TenantScheduledJobs(TenantMapper tenants, KnowledgeManagementServiceImpl knowledge,
            MemoryManagementServiceImpl memory, MemorySemanticServiceImpl semantic, RagImportService imports) {
        this.tenants = tenants; this.knowledge = knowledge; this.memory = memory; this.semantic = semantic;
        this.imports = imports;
    }
    /**
     * 处理知识库相关数据，并返回处理结果。
     */
    @Scheduled(fixedDelay = 4000) public void knowledge() { run("knowledge"); }

    /** 解析和索引分占一个调度线程。大工作簿向量化期间仍可领取其他文件并更新任务状态。 */
    @Scheduled(fixedDelay = 4000)
    public void parseDocuments() { run("import"); }
    /**
     * 处理记忆相关数据，并返回处理结果。
     */
    @Scheduled(fixedDelay = 3000) public void memory() { run("memory"); }
    /**
     * 处理语义相关数据，并返回处理结果。
     */
    @Scheduled(fixedDelay = 12000) public void semantic() { run("semantic"); }

    /**
     * 执行当前操作并返回处理结果。
     * @param type 业务类型或筛选类型。
     */
    private void run(String type) {
        List<Long> scopes = new ArrayList<Long>(); scopes.add(0L);
        for (Tenant tenant : tenants.selectList(new QueryWrapper<Tenant>().eq("enabled", true))) scopes.add(tenant.id);
        for (Long scope : scopes) {
            TenantContext.set(scope);
            try {
                if ("knowledge".equals(type)) knowledge.processIndexTasks();
                else if ("import".equals(type)) imports.processTasks();
                else if ("memory".equals(type)) memory.processTasks();
                else semantic.indexMemories();
            } catch (Exception error) {
                LOG.warn("租户后台任务执行失败：tenant={}, type={}, error={}", scope, type, error.getClass().getSimpleName());
            } finally { TenantContext.clear(); }
        }
    }
}
