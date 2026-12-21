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

    @AfterEach void clean() { TenantContext.clear(); ConsoleContext.clear(); }

    @Test void rejectsAnonymousAndForgedLoginForms() throws Exception {
        MockHttpServletResponse anonymous = run("GET", "/api/catalog/agents", null, null, new Capture());
        assertEquals(401, anonymous.getStatus());
        MockHttpServletResponse login = run("POST", "/api/auth/login", null, null, new Capture());
        assertEquals(403, login.getStatus());
    }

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

    @Test void platformApisRequirePlatformWorkspace() throws Exception {
        ConsoleIdentity operator = new ConsoleIdentity(1, 0, 1, "admin", "PLATFORM_ADMIN", false, "session", "csrf-value");
        when(auth.authenticate("session-token")).thenReturn(operator);
        assertEquals(403, run("GET", "/api/platform/tenants", "session-token", null, new Capture()).getStatus());
    }

    @Test void platformCannotEnterBusinessAndUnknownRoutesFailClosed() throws Exception {
        ConsoleIdentity operator = new ConsoleIdentity(1, 0, 0, "admin", "PLATFORM_ADMIN", false, "session", "csrf-value");
        when(auth.authenticate("session-token")).thenReturn(operator);
        when(permissions.effective(operator)).thenReturn(Set.of("platform.tenants.read", "tenant.models.read", "tenant.graph.run"));
        assertEquals(200, run("GET", "/api/platform/tenants", "session-token", null, new Capture()).getStatus());
        assertEquals(403, run("GET", "/api/model-configs", "session-token", null, new Capture()).getStatus());
        assertEquals(403, run("POST", "/api/graph/chat", "session-token", "csrf-value", new Capture()).getStatus());
        assertEquals(403, run("GET", "/api/future-unregistered", "session-token", null, new Capture()).getStatus());
    }

    @Test void revokedPermissionsAndGraphResourceDependenciesAreCheckedOnEveryRequest() throws Exception {
        ConsoleIdentity member = new ConsoleIdentity(10, 23, 23, "member", "TENANT_MEMBER", false, "session", "csrf-value");
        when(auth.authenticate("session-token")).thenReturn(member);
        when(permissions.effective(member)).thenReturn(Set.of("tenant.graph.run", "tenant.agents.read", "tenant.knowledge.read", "tenant.memory.read"))
                .thenReturn(Set.of("tenant.graph.run", "tenant.agents.read", "tenant.knowledge.read"));
        assertEquals(200, run("POST", "/api/graph/chat", "session-token", "csrf-value", new Capture()).getStatus());
        assertEquals(403, run("POST", "/api/graph/chat", "session-token", "csrf-value", new Capture()).getStatus());
    }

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

    @Test void pluginConfigurationRequiresAgentPermissions() throws Exception {
        ConsoleIdentity member = new ConsoleIdentity(10, 23, 23, "member", "TENANT_MEMBER", false, "session", "csrf-value");
        when(auth.authenticate("session-token")).thenReturn(member);
        when(permissions.effective(member)).thenReturn(Set.of("tenant.agents.read"));
        assertEquals(200, run("GET", "/api/agents/9/plugins", "session-token", null, new Capture()).getStatus());
        assertEquals(403, run("POST", "/api/agents/9/plugins", "session-token", "csrf-value", new Capture()).getStatus());
    }

    private MockHttpServletResponse run(String method, String path, String token, String csrf, Capture capture) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path); request.setRequestURI(path);
        request.addHeader("X-Tenant-ID", "999");
        if (token != null) request.setCookies(new Cookie("aic4j_session", token));
        if (csrf != null) request.addHeader("X-AIC4J-CSRF", csrf);
        MockHttpServletResponse response = new MockHttpServletResponse(); filter.doFilter(request, response, capture); return response;
    }
    private static class Capture implements FilterChain {
        long tenant = -1;
        public void doFilter(ServletRequest request, ServletResponse response) throws IOException {
            tenant = TenantContext.require();
        }
    }
    private static class PublicCapture implements FilterChain {
        boolean called;
        public void doFilter(ServletRequest request, ServletResponse response) { called = true; }
    }
}
