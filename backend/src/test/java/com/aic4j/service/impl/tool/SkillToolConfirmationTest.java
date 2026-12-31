package com.aic4j.service.impl.tool;

import com.aic4j.service.impl.skill.SkillSandboxServiceImpl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.aic4j.entity.AgentPlugin;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.AgentPluginMapper;
import com.aic4j.security.SecretCipher;
import com.aic4j.service.ModelService;
import com.aic4j.service.SkillRuntimeService;
import com.aic4j.service.SkillSandboxService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 未经本次确认，即使模型编造调用也不能执行技能外部工具。 */
class SkillToolConfirmationTest {
    /**
     * 验证普通智能体工具同样需要用户确认，且必须在当前计划中。
     */
    @Test void ordinaryAgentToolAlsoRequiresConfirmationAndTheCurrentPlan() {
        AgentPluginMapper mapper = mock(AgentPluginMapper.class); ModelService models = mock(ModelService.class);
        AgentPlugin plugin = new AgentPlugin(); plugin.id = 10L; plugin.agentId = 7L; plugin.toolId = "external";
        plugin.name = "外部工具"; plugin.description = "外部工具"; plugin.schemaJson = "{\"type\":\"object\",\"properties\":{}}"; plugin.enabled = true;
        when(mapper.selectList(any())).thenReturn(List.of(plugin));
        SafeRemoteClient remote = mock(SafeRemoteClient.class);
        AgentPluginServiceImpl service = new AgentPluginServiceImpl(mapper, mock(AgentMapper.class), models,
                mock(SecretCipher.class), remote, new ObjectMapper(), mock(SkillRuntimeService.class), mock(SkillSandboxService.class), mock(ToolDirectory.class));
        assertEquals("", service.run(7L, "DEEPSEEK", "test", "系统", "消息", Map.of(), 0L, false, List.of("external")));
        assertEquals("", service.run(7L, "DEEPSEEK", "test", "系统", "消息", Map.of(), 0L, true, List.of("another")));
        verifyNoInteractions(models, remote);
    }

    /**
     * 验证模型提出工具调用时不能绕过用户确认。
     */
    @Test void modelCannotBypassConfirmation() {
        AgentPluginMapper mapper = mock(AgentPluginMapper.class); ModelService models = mock(ModelService.class);
        SafeRemoteClient remote = mock(SafeRemoteClient.class); SkillRuntimeService skills = mock(SkillRuntimeService.class);
        SkillSandboxService sandbox = mock(SkillSandboxService.class);
        AgentPlugin plugin = new AgentPlugin(); plugin.id = 10L; plugin.agentId = 7L; plugin.toolId = "external";
        plugin.name = "外部工具"; plugin.description = "外部工具"; plugin.protocol = "HTTP_JSON";
        plugin.endpointUrl = "https://example.com/tool"; plugin.schemaJson = "{\"type\":\"object\",\"properties\":{}}"; plugin.enabled = true;
        when(mapper.selectList(any())).thenReturn(List.of(plugin)); when(mapper.selectById(10L)).thenReturn(plugin);
        when(skills.allowedTools(5L, 7L)).thenReturn(List.of("external"));
        Map<String, Object> call = Map.of("id", "call-1", "function", Map.of("name", "plugin_10", "arguments", "{}"));
        when(models.toolStep(anyString(), anyString(), anyList(), anyList())).thenReturn(Map.of("tool_calls", List.of(call)));
        final AgentPluginServiceImpl service = new AgentPluginServiceImpl(mapper, mock(AgentMapper.class), models,
                mock(SecretCipher.class), remote, new ObjectMapper(), skills, sandbox, mock(ToolDirectory.class));
        assertThrows(IllegalStateException.class, new Executable()
        {
        /**
         * 执行当前操作并返回处理结果。
         */
        public void execute() {
            service.run(7L, "DEEPSEEK", "test", "系统", "消息", Map.of(), 5L, false);
        } });
        verifyNoInteractions(remote);
    }

    /**
     * 验证普通智能体只执行已确认且在计划内的工具，并在执行前再次校验。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void ordinaryAgentRunsOnlyConfirmedPlannedToolAndChecksItAgain() throws Exception {
        AgentPluginMapper mapper = mock(AgentPluginMapper.class); ModelService models = mock(ModelService.class);
        AgentPlugin plugin = new AgentPlugin(); plugin.id = 10L; plugin.agentId = 7L; plugin.toolId = "external";
        plugin.name = "外部工具"; plugin.description = "外部工具"; plugin.protocol = "HTTP_JSON";
        plugin.endpointUrl = "https://example.com/tool"; plugin.schemaJson = "{\"type\":\"object\",\"properties\":{}}"; plugin.enabled = true;
        when(mapper.selectList(any())).thenReturn(List.of(plugin)); when(mapper.selectById(10L)).thenReturn(plugin);
        Map<String, Object> call = Map.of("id", "call-1", "function", Map.of("name", "plugin_10", "arguments", "{}"));
        when(models.toolStep(anyString(), anyString(), anyList(), anyList()))
                .thenReturn(Map.of("tool_calls", List.of(call)), Map.of("content", "完成"));
        SafeRemoteClient remote = mock(SafeRemoteClient.class);
        when(remote.postPlugin(anyString(), anyString(), eq(""), isNull(), isNull(), isNull()))
                .thenReturn(new SafeRemoteClient.PluginResponse("结果", null));
        AgentPluginServiceImpl service = new AgentPluginServiceImpl(mapper, mock(AgentMapper.class), models,
                mock(SecretCipher.class), remote, new ObjectMapper(), mock(SkillRuntimeService.class), mock(SkillSandboxService.class), mock(ToolDirectory.class));
        assertTrue(service.run(7L, "DEEPSEEK", "test", "系统", "消息", Map.of(), 0L, true, List.of("external")).contains("结果"));
        verify(mapper).selectById(10L);
        verify(remote).postPlugin(anyString(), anyString(), eq(""), isNull(), isNull(), isNull());
    }

    /**
     * 验证技能脚本沙箱默认关闭。
     */
    @Test void sandboxIsClosedByDefault() {
        final SkillSandboxServiceImpl sandbox = new SkillSandboxServiceImpl(new ObjectMapper());
        assertThrows(IllegalStateException.class, new Executable()
        {
        /**
         * 执行当前操作并返回处理结果。
         */
        public void execute() { sandbox.executePython("print('x')", ""); } });
    }

    /**
     * 验证已确认且获授权的工具可以运行，并留下审计记录。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void confirmedAllowedToolRunsAndIsAudited() throws Exception {
        AgentPluginMapper mapper = mock(AgentPluginMapper.class); ModelService models = mock(ModelService.class);
        SafeRemoteClient remote = mock(SafeRemoteClient.class); SkillRuntimeService skills = mock(SkillRuntimeService.class);
        AgentPlugin plugin = new AgentPlugin(); plugin.id = 10L; plugin.agentId = 7L; plugin.toolId = "external";
        plugin.name = "外部工具"; plugin.description = "外部工具"; plugin.protocol = "HTTP_JSON";
        plugin.endpointUrl = "https://example.com/tool"; plugin.schemaJson = "{\"type\":\"object\",\"properties\":{}}"; plugin.enabled = true;
        when(mapper.selectList(any())).thenReturn(List.of(plugin)); when(mapper.selectById(10L)).thenReturn(plugin);
        when(skills.allowedTools(5L, 7L)).thenReturn(List.of("external"));
        Map<String, Object> call = Map.of("id", "call-1", "function", Map.of("name", "plugin_10", "arguments", "{}"));
        when(models.toolStep(anyString(), anyString(), anyList(), anyList()))
                .thenReturn(Map.of("tool_calls", List.of(call)), Map.of("content", "完成"));
        when(remote.postPlugin(anyString(), anyString(), eq(""), isNull(), isNull(), isNull()))
                .thenReturn(new SafeRemoteClient.PluginResponse("结果", null));
        AgentPluginServiceImpl service = new AgentPluginServiceImpl(mapper, mock(AgentMapper.class), models,
                mock(SecretCipher.class), remote, new ObjectMapper(), skills, mock(SkillSandboxService.class), mock(ToolDirectory.class));
        assertTrue(service.run(7L, "DEEPSEEK", "test", "系统", "消息", Map.of(), 5L, true).contains("结果"));
        verify(skills).recordStep(5L, 7L, "TOOL", "external", "SUCCESS");
        verify(remote).postPlugin(anyString(), anyString(), eq(""), isNull(), isNull(), isNull());
    }
}
