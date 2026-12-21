package com.aic4j.security;

import com.aic4j.service.ConsoleAuthService;
import com.aic4j.service.PermissionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** 服务端统一鉴权；租户范围来自会话或第三方凭据，不信任请求中的租户标识。 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class ConsoleAuthenticationFilter extends OncePerRequestFilter {
    private final ConsoleAuthService auth;
    private final ObjectMapper json;
    private final PermissionService permissions;
    public ConsoleAuthenticationFilter(ConsoleAuthService auth, ObjectMapper json, PermissionService permissions) {
        this.auth = auth; this.json = json; this.permissions = permissions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        TenantContext.clear(); ConsoleContext.clear();
        try {
            String path = request.getRequestURI();
            if (!path.startsWith("/api/")) { chain.doFilter(request, response); return; }
            response.setHeader("Cache-Control", "no-store");
            if (path.equals("/api/auth/login") && "POST".equals(request.getMethod())) {
                if (!"1".equals(request.getHeader("X-AIC4J-Request"))) { reject(response, 403, "请求来源无效"); return; }
                chain.doFilter(request, response); return;
            }
            // 开放接口在各自控制器中校验绑定智能体的接入凭据，再建立租户范围。
            if (path.startsWith("/api/open/v1/")) { chain.doFilter(request, response); return; }
            // 百炼兼容路由自行校验 API Key 或用户令牌；只放行明确的应用调用入口。
            if ("POST".equals(request.getMethod()) && path.matches("/api/v1/apps/[A-Za-z0-9_-]{1,120}/completion")) {
                chain.doFilter(request, response); return;
            }
            ConsoleIdentity identity = auth.authenticate(cookie(request));
            if (identity == null) { reject(response, 401, "请先登录或会话已失效"); return; }
            if (identity.mustChangePassword() && !path.equals("/api/auth/session")
                    && !path.equals("/api/auth/password") && !path.equals("/api/auth/logout")) {
                reject(response, 403, "首次登录请先修改密码"); return;
            }
            if (!safe(request.getMethod()) && !csrf(identity.csrfToken(), request.getHeader("X-AIC4J-CSRF"))) {
                reject(response, 403, "请求校验失败，请刷新页面后重试"); return;
            }
            ConsoleContext.set(identity); TenantContext.set(identity.workspaceTenantId());
            if (!permitted(identity, request.getMethod(), path)) { reject(response, 403, "当前账号没有操作权限"); return; }
            chain.doFilter(request, response);
        } finally { TenantContext.clear(); ConsoleContext.clear(); }
    }

    private boolean permitted(ConsoleIdentity identity, String method, String path) {
        if (("GET".equals(method) && (path.equals("/api/auth/session") || path.equals("/api/auth/workspaces")))
                || ("POST".equals(method) && (path.equals("/api/auth/logout") || path.equals("/api/auth/password")
                || path.equals("/api/auth/workspace")))) return true;
        if (identity.workspaceTenantId() != identity.subjectTenantId()) return false;
        String mappedMethod = "HEAD".equals(method) ? "GET" : method;
        String required = PermissionRoutes.required(mappedMethod, path, identity.subjectTenantId() == 0);
        if (required == null) return false;
        java.util.Set<String> granted = permissions.effective(identity);
        if (("tenant.skills.write".equals(required) || "tenant.skills.publish".equals(required))
                && !granted.contains("tenant.skills.read")) return false;
        if ("tenant.skills.run".equals(required) && (!granted.contains("tenant.skills.read")
                || !granted.contains("tenant.graph.run") || !granted.contains("tenant.agents.read")
                || !granted.contains("tenant.knowledge.read") || !granted.contains("tenant.memory.read"))) return false;
        // 查看和修改技能挂载或第三方授权时，还必须具有技能查看权限。
        if ((path.matches("/api/agents/[0-9]+/skills(/[0-9]+)?") || path.matches("/api/access-keys/[0-9]+/skills"))
                && !granted.contains("tenant.skills.read")) return false;
        // 图执行结果和检查点可能包含知识片段、长期记忆及历史绑定，必须同时获得两类查看权限。
        if ("tenant.graph.run".equals(required) && (!granted.contains("tenant.knowledge.read")
                || !granted.contains("tenant.memory.read"))) return false;
        return granted.contains(required);
    }

    private boolean safe(String method) { return "GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method); }
    private boolean csrf(String expected, String supplied) {
        return expected != null && supplied != null && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8));
    }
    private String cookie(HttpServletRequest request) {
        if (request.getCookies() != null) for (Cookie item : request.getCookies())
            if ("aic4j_session".equals(item.getName())) return item.getValue();
        return null;
    }
    private void reject(HttpServletResponse response, int code, String message) throws IOException {
        response.setStatus(code); response.setCharacterEncoding("UTF-8"); response.setContentType("application/json");
        json.writeValue(response.getWriter(), Map.of("message", message));
    }
}
