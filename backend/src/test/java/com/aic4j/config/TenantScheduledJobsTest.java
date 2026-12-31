package com.aic4j.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.aic4j.entity.Tenant;
import com.aic4j.mapper.TenantMapper;
import com.aic4j.security.TenantContext;
import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.MemoryManagementService;
import com.aic4j.service.MemorySemanticService;
import com.aic4j.service.RagImportService;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;

/** 验证调度入口的任务分派及失败后的线程清理，避免依赖真实队列。 */
class TenantScheduledJobsTest {
    private final TenantMapper tenants = mock(TenantMapper.class);
    private final KnowledgeManagementService knowledge = mock(KnowledgeManagementService.class);
    private final MemoryManagementService memory = mock(MemoryManagementService.class);
    private final MemorySemanticService semantic = mock(MemorySemanticService.class);
    private final RagImportService imports = mock(RagImportService.class);
    private final TenantScheduledJobs jobs = new TenantScheduledJobs(tenants, knowledge, memory, semantic, imports);

    /** 前一个租户抛错时，后一个租户仍能执行，最后一个租户抛错也不能污染线程。 */
    @Test
    void releasesContextAfterFailures() {
        Tenant first = new Tenant();
        first.id = 11L;
        Tenant second = new Tenant();
        second.id = 12L;
        when(tenants.selectList(any())).thenReturn(List.of(first, second));
        List<Long> visited = new ArrayList<>();
        doAnswer(new Answer<Void>() {
            @Override
            public Void answer(InvocationOnMock call) {
                visited.add(TenantContext.require());
                throw new IllegalStateException("模拟当前租户任务失败");
            }
        }).when(memory).processTasks();

        jobs.memory();

        assertEquals(List.of(0L, 11L, 12L), visited);
        assertNull(TenantContext.optional());
    }

    /** 没有启用租户时仍执行一次平台任务，每个入口只调用自己的服务方法。 */
    @Test
    void dispatchesEachQueueOnce() {
        jobs.parseDocuments();
        jobs.knowledge();
        jobs.memory();
        jobs.semantic();

        verify(imports).processTasks();
        verify(knowledge).processIndexTasks();
        verify(memory).processTasks();
        verify(semantic).indexMemories();
        verifyNoMoreInteractions(imports, knowledge, memory, semantic);
        assertNull(TenantContext.optional());
    }
}
