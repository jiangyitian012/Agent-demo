package com.aic4j.service.impl.conversation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aic4j.entity.Agent;
import com.aic4j.entity.Prompt;
import com.aic4j.mapper.AgentContextOptionsMapper;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.AgentOptionsMapper;
import com.aic4j.mapper.GraphPolicyMapper;
import com.aic4j.mapper.ModelConfigMapper;
import com.aic4j.mapper.PromptMapper;
import com.aic4j.service.GraphTurn;
import com.aic4j.service.MemoryManagementService;
import com.aic4j.service.PermissionService;
import com.aic4j.service.impl.tool.ToolDirectory;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 验证恢复时重建的实体绑定与提示词，输入检查不需要连接 Redis 或调用供应商。 */
class GraphInputAssemblerTest {
    private final AgentMapper agents = mock(AgentMapper.class);
    private final PromptMapper prompts = mock(PromptMapper.class);
    private final MemoryManagementService memory = mock(MemoryManagementService.class);
    private final GraphInputAssembler inputs = new GraphInputAssembler(agents, mock(GraphPolicyMapper.class),
            new TurnReceipts(null, null, new ObjectMapper()), mock(AgentOptionsMapper.class),
            mock(AgentContextOptionsMapper.class), prompts, mock(ModelConfigMapper.class),
            mock(ToolDirectory.class), memory, mock(PermissionService.class));

    /** 同时准备默认库和显式挂载，检查默认库只在未挂载时参与绑定。 */
    @BeforeEach
    void prepare() {
        Agent agent = new Agent();
        agent.id = 1L;
        agent.provider = "DEMO";
        agent.model = "bound";
        agent.memoryLibraryId = 9L;
        agent.promptId = 2L;
        Prompt prompt = new Prompt();
        prompt.content = "{{user_key}}/{{topic}}/{{message}}";
        when(agents.selectById(1L)).thenReturn(agent);
        when(prompts.selectById(2L)).thenReturn(prompt);
    }

    /** 模板使用展示标识，检查点绑定使用逐库实体，缺少自定义字段的库保留空占位。 */
    @Test
    void separatesPublicNameFromInternalSubject() {
        when(memory.mounts(1L)).thenReturn(List.of(Map.of("libraryId", "7", "entityIdField", "userId"),
                Map.of("libraryId", "8", "entityIdField", "pet")));
        GraphTurn turn = new GraphTurn(1L, "internal", "s", "问题", Map.of(), "display",
                Map.of("7", "scoped"), Map.of("topic", "话题"), "bound", true, 4L,
                null, null, null, null, null, false);
        Map<String, Object> state = inputs.assemble(turn);
        assertEquals(Map.of("7", "scoped", "8", ""), state.get("entityBindings"));
        assertEquals("display/话题/问题", state.get("systemPrompt"));
        assertEquals("internal", state.get("userKey"));
    }

    /** 旧默认库、默认轮数和配置摘要在调试与普通调用之间一致。 */
    @Test
    void debugAndChatShareConfiguration() {
        GraphTurn turn = GraphTurn.console(1L, "u", "s", "问题", Map.of(), null, null, null);
        Map<String, Object> state = inputs.debug(1L, "u", "问题", Map.of());
        assertEquals(inputs.assemble(turn), state);
        assertEquals(Map.of("9", "u"), state.get("entityBindings"));
        assertEquals(6, state.get("historyTurns"));
    }

    /** 内置用户字段和内部按库键均不能从普通实体字段覆盖。 */
    @Test
    void rejectsUntrustedIdentityFields() {
        for (String key : List.of("userId", "external_user_id", "aic4jLibrary_9")) {
            assertThrows(IllegalArgumentException.class, new Executable() {
                @Override
                public void execute() {
                    inputs.debug(1L, "u", "问题", Map.of(key, "other"));
                }
            });
        }
    }
}
