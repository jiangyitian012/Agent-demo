package com.aic4j.service.impl.access;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aic4j.entity.Agent;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.MemoryMountMapper;
import com.aic4j.mapper.TenantMapper;
import com.aic4j.security.SecretCipher;
import com.aic4j.security.TenantContext;
import com.aic4j.service.AccessKeyService;
import com.aic4j.service.AgentPluginService;
import com.aic4j.service.AttachmentService;
import com.aic4j.service.DashScopeApplicationService;
import com.aic4j.service.ExternalSubjectService;
import com.aic4j.service.GraphService;
import com.aic4j.service.UserTokenService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RBucket;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

/** 兼容接口的工具确认扩展只传递本次范围，不依赖真实 Redis 和数据库。 */
class DashScopeToolPlanningTest {
    /**
     * 删除或清理Dash范围工具Planning测试操作。
     */
    @AfterEach void clear() { TenantContext.clear(); }

    /**
     * 验证兼容接口把显式工具确认范围传入图对话。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void compatibleRequestPassesTheExplicitConfirmationScope() throws Exception {
        TenantContext.set(2L);
        UserTokenService tokens = mock(UserTokenService.class);
        when(tokens.authenticate("Bearer aic4ju_test", 7L)).thenReturn(
                new UserTokenService.Identity(7, 3, "scoped-subject", "user-one", "token-id", 9));
        AgentMapper agents = mock(AgentMapper.class); Agent agent = new Agent(); agent.id = 7L;
        when(agents.selectById(7L)).thenReturn(agent);
        MemoryMountMapper mounts = mock(MemoryMountMapper.class); when(mounts.selectList(any())).thenReturn(List.of());
        RedissonClient redis = mock(RedissonClient.class);
        @SuppressWarnings("unchecked") RBucket<String> bucket = mock(RBucket.class);
        when(redis.<String>getBucket(anyString(), eq(StringCodec.INSTANCE))).thenReturn(bucket);
        when(bucket.trySet(anyString(), eq(1L), eq(TimeUnit.HOURS))).thenReturn(true);
        RLock lock = mock(RLock.class); when(redis.getLock(anyString())).thenReturn(lock);
        when(lock.tryLock(eq(30L), eq(TimeUnit.SECONDS))).thenReturn(true);
        AgentPluginService plugins = mock(AgentPluginService.class);
        when(plugins.validateParameters(eq(7L), anyLong(), any())).thenReturn(Map.of());
        AttachmentService attachments = mock(AttachmentService.class);
        AttachmentService.Bundle empty = new AttachmentService.Bundle(List.of(), List.of());
        when(attachments.resolve(anyList(), anyList())).thenReturn(empty);
        when(attachments.merge(any(), any())).thenReturn(empty);
        GraphService graph = mock(GraphService.class);
        when(graph.chatCompatible(eq(7L), anyString(), anyString(), eq("查询"), anyMap(), anyMap(),
                isNull(), eq("user-one"), eq(9L), eq(true), eq(List.of("weather"))))
                .thenReturn(Map.of("response", "完成"));
        ObjectMapper json = new ObjectMapper();
        DashScopeApplicationServiceImpl service = new DashScopeApplicationServiceImpl(mock(AccessKeyService.class), tokens,
                mock(ExternalSubjectService.class), agents, mounts, mock(TenantMapper.class), graph, redis, json,
                attachments, mock(SecretCipher.class), plugins);
        DashScopeApplicationService.Invocation invocation = service.prepare("7", "Bearer aic4ju_test", null,
                json.readTree("{\"input\":{\"prompt\":\"查询\"},\"parameters\":{\"aic4j_confirm_tools\":true,\"aic4j_confirmed_tool_ids\":[\"weather\"]}}"));
        assertTrue(invocation.confirmTools()); assertEquals(List.of("weather"), invocation.confirmedToolIds());
        assertEquals("完成", service.execute(invocation, null, null).text());
        verify(graph).chatCompatible(eq(7L), anyString(), anyString(), eq("查询"), anyMap(), anyMap(),
                isNull(), eq("user-one"), eq(9L), eq(true), eq(List.of("weather")));
    }
}
