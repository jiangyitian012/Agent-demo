package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aic4j.controller.open.OpenChatController;
import com.aic4j.entity.MemoryMount;
import com.aic4j.mapper.MemoryMountMapper;
import com.aic4j.service.GraphService;
import com.aic4j.service.UserTokenService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 第三方工具确认不能改变用户令牌绑定的长期记忆实体。 */
class OpenChatRoutingIdentityTest {
    /**
     * 验证确认指定工具后，对话仍使用已认证的用户实体。
     */
    @Test void scopedToolConfirmationKeepsTheAuthenticatedSubject() {
        UserTokenService tokens = mock(UserTokenService.class);
        GraphService graph = mock(GraphService.class);
        MemoryMountMapper mounts = mock(MemoryMountMapper.class);
        when(tokens.authenticate("Bearer token", 7L)).thenReturn(new UserTokenService.Identity(7, 3, "scoped-subject", "user-one", "token-id", 9));
        MemoryMount mount = new MemoryMount(); mount.entityIdField = "userId";
        when(mounts.selectList(any())).thenReturn(List.of(mount));
        when(graph.chatExternal(eq(7L), eq("scoped-subject"), eq("session"), eq("查询"), anyMap(),
                eq("user-one"), eq(9L), isNull(), isNull(), isNull(), eq(true), eq(List.of("weather"))))
                .thenReturn(Map.of("response", "ok"));
        OpenChatController controller = new OpenChatController(tokens, graph, mounts);
        OpenChatController.ChatRequest input = new OpenChatController.ChatRequest(7L, null, "user-one", "session", "查询",
                Map.of("customerId", "user-one"), null, true, List.of("weather"));
        assertEquals("ok", controller.chat("Bearer token", input).get("response"));
        verify(graph).chatExternal(eq(7L), eq("scoped-subject"), eq("session"), eq("查询"),
                eq(Map.of("customerId", "scoped-subject", "userId", "scoped-subject")), eq("user-one"), eq(9L),
                isNull(), isNull(), isNull(), eq(true), eq(List.of("weather")));
    }

    /**
     * 验证工具确认参数不能覆盖当前已认证用户的身份。
     */
    @Test void anotherUserCannotBeSmuggledInWithToolConfirmation() {
        UserTokenService tokens = mock(UserTokenService.class);
        final GraphService graph = mock(GraphService.class);
        when(tokens.authenticate("Bearer token", 7L)).thenReturn(new UserTokenService.Identity(7, 3, "scoped-subject", "user-one", "token-id", 9));
        final OpenChatController controller = new OpenChatController(tokens, graph, mock(MemoryMountMapper.class));
        final OpenChatController.ChatRequest input = new OpenChatController.ChatRequest(7L, null, "someone-else", "session", "查询",
                Map.of(), null, true, List.of("weather"));
        assertThrows(SecurityException.class, new Executable()
        {
        /**
         * 执行当前操作并返回处理结果。
         */
        public void execute() { controller.chat("Bearer token", input); } });
        verifyNoInteractions(graph);
    }
}
