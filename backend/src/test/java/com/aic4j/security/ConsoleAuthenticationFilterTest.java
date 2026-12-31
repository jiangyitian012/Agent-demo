package com.aic4j.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.aic4j.service.ConsoleAuthService;
import com.aic4j.service.PermissionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** 验证服务端认证、CSRF、角色门禁和请求上下文清理。 */
class ConsoleAuthenticationFilterTest {
    private final ConsoleAuthService auth = mock(ConsoleAuthService.class);
    private final PermissionService permissions = mock(PermissionService.class);
    private final ConsoleAuthenticationFilter filter = new ConsoleAuthenticationFilter(auth, new ObjectMapper(), permissions);

    /**
     * 处理清理相关数据，并返回处理结果。
     */
    @AfterEach void clean() { TenantContext.clear(); ConsoleContext.clear(); }

    /**
     * 验证未登录请求和不符合来源校验的登录请求被拒绝。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void rejectsAnonymousAndForgedLoginForms() throws Exception {
        MockHttpServletResponse anonymous = run("GET", "/api/catalog/agents", null, null, new Capture());
        assertEquals(401, anonymous.getStatus());
        MockHttpServletResponse login = run("POST", "/api/auth/login", null, null, new Capture());
        assertEquals(403, login.getStatus());
    }

    /**
     * 验证普通成员不能越权写入，也不能通过请求头选择其他租户。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void memberCannotWriteAndCannotChooseTenantByHeader() throws Exception {
        ConsoleIdentity member = new ConsoleIdentity(10, 23, 23, "member", "TENANT_MEMBER", false, "session", "csrf-value");
        when(auth.authenticate("session-token")).thenReturn(member);
        when(permissions.effective(member)).thenReturn(Set.of("tenant.prompts.read"));
        Capture capture = new Capture();
        MockHttpServletResponse read = run("GET", "/api/catalog/prompts", "session-token", null, capture);
        assertEquals(200, read.getStatus()); assertEquals(23L, capture.tenant);
        assertNull(TenantContext.optional());
        MockHttpServletResponse missingCsrf = run("POST", "/api/catalog/prompts", "session-token", null, new Capture());
        assertEquals(403, missingCsrf.getStatus());
        MockHttpServletResponse denied = run("POST", "/api/catalog/prompts", "session-token", "csrf-value", new Capture());
        assertEquals(403, denied.getStatus());
    }

    /**
     * 验证平台管理接口要求平台工作区身份。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void platformApisRequirePlatformWorkspace() throws Exception {
        ConsoleIdentity operator = new ConsoleIdentity(1, 0, 1, "admin", "PLATFORM_ADMIN", false, "session", "csrf-value");
        when(auth.authenticate("session-token")).thenReturn(operator);
        assertEquals(403, run("GET", "/api/platform/tenants", "session-token", null, new Capture()).getStatus());
    }

    /**
     * 验证平台账号不能进入租户业务接口，未登记路由默认拒绝。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void platformCannotEnterBusinessAndUnknownRoutesFailClosed() throws Exception {
        ConsoleIdentity operator = new ConsoleIdentity(1, 0, 0, "admin", "PLATFORM_ADMIN", false, "session", "csrf-value");
        when(auth.authenticate("session-token")).thenReturn(operator);
        when(permissions.effective(operator)).thenReturn(Set.of("platform.tenants.read", "tenant.models.read", "tenant.graph.run"));
        assertEquals(200, run("GET", "/api/platform/tenants", "session-token", null, new Capture()).getStatus());
        assertEquals(403, run("GET", "/api/model-configs", "session-token", null, new Capture()).getStatus());
        assertEquals(403, run("POST", "/api/graph/chat", "session-token", "csrf-value", new Capture()).getStatus());
        assertEquals(403, run("GET", "/api/future-unregistered", "session-token", null, new Capture()).getStatus());
    }

    /**
     * 验证权限撤销后立即生效，图执行同时检查依赖的知识和记忆读取权限。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void revokedPermissionsAndGraphResourceDependenciesAreCheckedOnEveryRequest() throws Exception {
        ConsoleIdentity member = new ConsoleIdentity(10, 23, 23, "member", "TENANT_MEMBER", false, "session", "csrf-value");
        when(auth.authenticate("session-token")).thenReturn(member);
        when(permissions.effective(member)).thenReturn(Set.of("tenant.graph.run", "tenant.agents.read", "tenant.knowledge.read", "tenant.memory.read"))
                .thenReturn(Set.of("tenant.graph.run", "tenant.agents.read", "tenant.knowledge.read"));
        assertEquals(200, run("POST", "/api/graph/chat", "session-token", "csrf-value", new Capture()).getStatus());
        assertEquals(403, run("POST", "/api/graph/chat", "session-token", "csrf-value", new Capture()).getStatus());
    }

    /**
     * 验证只有指定的百炼兼容 POST 调用入口交由其自身执行凭据校验。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void onlyDashscopeCompletionPostReachesItsOwnCredentialValidation() throws Exception {
        PublicCapture allowed = new PublicCapture();
        MockHttpServletRequest post = new MockHttpServletRequest("POST", "/api/v1/apps/9/completion");
        post.setRequestURI("/api/v1/apps/9/completion");
        filter.doFilter(post, new MockHttpServletResponse(), allowed);
        assertTrue(allowed.called);
        for (String path : java.util.List.of("/api/v1/apps/9/completion/extra", "/api/v1/apps/9/other")) {
            PublicCapture denied = new PublicCapture();
            MockHttpServletRequest request = new MockHttpServletRequest("POST", path); request.setRequestURI(path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, denied);
            assertFalse(denied.called); assertEquals(401, response.getStatus());
        }
        PublicCapture denied = new PublicCapture();
        MockHttpServletRequest get = new MockHttpServletRequest("GET", "/api/v1/apps/9/completion");
        get.setRequestURI("/api/v1/apps/9/completion");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(get, response, denied);
        assertFalse(denied.called); assertEquals(401, response.getStatus());
    }

    /** 单独的智能体查看权限不能读取服务端点，挂载权限也不能用于修改连接凭据。 */
    @Test void pluginConfigurationRequiresAgentAndToolPermissions() throws Exception {
        ConsoleIdentity member = new ConsoleIdentity(10, 23, 23, "member", "TENANT_MEMBER", false, "session", "csrf-value");
        when(auth.authenticate("session-token")).thenReturn(member);
        when(permissions.effective(member)).thenReturn(Set.of("tenant.agents.read"));
        assertEquals(403, run("GET", "/api/agents/9/plugins", "session-token", null, new Capture()).getStatus());
        when(permissions.effective(member)).thenReturn(Set.of("tenant.agents.read", "tenant.tools.read"));
        assertEquals(200, run("GET", "/api/agents/9/plugins", "session-token", null, new Capture()).getStatus());
        assertEquals(200, run("GET", "/api/tool-servers", "session-token", null, new Capture()).getStatus());
        assertEquals(403, run("POST", "/api/tool-servers/6/probe", "session-token", "csrf-value", new Capture()).getStatus());
        assertEquals(403, run("POST", "/api/agents/9/tool-bindings", "session-token", "csrf-value", new Capture()).getStatus());
        when(permissions.effective(member)).thenReturn(Set.of("tenant.agents.write", "tenant.tools.read", "tenant.tools.bind"));
        assertEquals(200, run("POST", "/api/agents/9/tool-bindings", "session-token", "csrf-value", new Capture()).getStatus());
        assertEquals(403, run("POST", "/api/agents/9/plugins", "session-token", "csrf-value", new Capture()).getStatus());
        when(permissions.effective(member)).thenReturn(Set.of("tenant.agents.write", "tenant.tools.read", "tenant.tools.bind", "tenant.tools.write"));
        assertEquals(200, run("POST", "/api/agents/9/plugins", "session-token", "csrf-value", new Capture()).getStatus());
        assertEquals(200, run("POST", "/api/tool-servers/6/probe", "session-token", "csrf-value", new Capture()).getStatus());
    }

    /** 仅有凭据管理权限不得擅自授权工具；平台账号即使异常携带租户权限也不能访问。 */
    @Test void toolGrantsNeedBothCapabilitiesAndTenantWorkspace() throws Exception {
        ConsoleIdentity member = new ConsoleIdentity(10, 23, 23, "member", "TENANT_MEMBER", false, "session", "csrf-value");
        when(auth.authenticate("session-token")).thenReturn(member);
        when(permissions.effective(member)).thenReturn(Set.of("tenant.access.read", "tenant.access.write", "tenant.tools.read"));
        assertEquals(200, run("GET", "/api/access-keys/1/tools", "session-token", null, new Capture()).getStatus());
        assertEquals(403, run("PUT", "/api/access-keys/1/tools", "session-token", "csrf-value", new Capture()).getStatus());
        when(permissions.effective(member)).thenReturn(Set.of("tenant.access.read", "tenant.access.write", "tenant.tools.read", "tenant.tools.grant"));
        assertEquals(200, run("PUT", "/api/access-keys/1/tools", "session-token", "csrf-value", new Capture()).getStatus());
        ConsoleIdentity platform = new ConsoleIdentity(1, 0, 0, "admin", "PLATFORM_ADMIN", false, "session", "csrf-value");
        when(auth.authenticate("session-token")).thenReturn(platform);
        when(permissions.effective(platform)).thenReturn(Set.of("tenant.tools.read", "tenant.tools.write"));
        assertEquals(403, run("GET", "/api/tool-servers", "session-token", null, new Capture()).getStatus());
    }

    /**
     * 执行当前操作并返回处理结果。
     * @param method HTTP 请求方法。
     * @param path 请求路径。
     * @param token 访问令牌文本。
     * @param csrf CSRF文本值。
     * @param capture 本次处理使用的capture对象。
     * @return 返回本次处理得到的控制台Authentication过滤测试操作对象或结果。
     * @throws Exception 数据处理、模型调用或外部依赖执行失败时抛出。
     */
    private MockHttpServletResponse run(String method, String path, String token, String csrf, Capture capture) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path); request.setRequestURI(path);
        request.addHeader("X-Tenant-ID", "999");
        if (token != null) request.setCookies(new Cookie("aic4j_session", token));
        if (csrf != null) request.addHeader("X-AIC4J-CSRF", csrf);
        MockHttpServletResponse response = new MockHttpServletResponse(); filter.doFilter(request, response, capture); return response;
    }
    /**
     * 后端数据或处理对象，负责承载Capture相关信息。
     */
    private static class Capture implements FilterChain {
        long tenant = -1;
        /**
         * 处理执行过滤相关数据，并返回处理结果。
         * @param request 当前 HTTP 请求。
         * @param response 当前 HTTP 响应。
         * @throws IOException 文件或流读写失败时抛出。
         */
        public void doFilter(ServletRequest request, ServletResponse response) throws IOException {
            tenant = TenantContext.require();
        }
    }
    /**
     * 后端数据或处理对象，负责承载Public Capture相关信息。
     */
    private static class PublicCapture implements FilterChain {
        boolean called;
        /**
         * 处理执行过滤相关数据，并返回处理结果。
         * @param request 当前 HTTP 请求。
         * @param response 当前 HTTP 响应。
         */
        public void doFilter(ServletRequest request, ServletResponse response) { called = true; }
    }
}
