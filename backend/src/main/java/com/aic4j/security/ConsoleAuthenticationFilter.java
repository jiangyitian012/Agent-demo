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

/**
 * 管理端请求鉴权过滤器：恢复登录身份，校验会话、首次改密、CSRF 和接口权限。
 * 租户上下文来自服务端会话；开放接口和百炼兼容调用由各自入口校验第三方凭据。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class ConsoleAuthenticationFilter extends OncePerRequestFilter {
    private final ConsoleAuthService auth;
    private final ObjectMapper json;
    private final PermissionService permissions;
    /**
     * 注入会话认证、权限计算和错误响应序列化所需的组件。
     *
     * @param auth 根据会话 Cookie 恢复管理端身份的服务
     * @param json 写入 JSON 错误响应的工具
     * @param permissions 计算当前身份有效权限的服务
     */
    public ConsoleAuthenticationFilter(ConsoleAuthService auth, ObjectMapper json, PermissionService permissions) {
        this.auth = auth; this.json = json; this.permissions = permissions;
    }

    /**
     * 按请求类型执行登录会话、CSRF 和接口权限检查。
     * 非 API 请求直接放行；登录入口、开放接口和明确的百炼兼容入口走各自认证方式。
     * 管理端请求认证成功后才设置身份与租户上下文；无论请求成功与否都会在 finally 清理线程上下文。
     *
     * @param request 当前 HTTP 请求，包含路径、方法、Cookie 和 CSRF 请求头
     * @param response 用于设置禁止缓存和写入鉴权失败结果的响应
     * @param chain 鉴权通过后继续执行的 Servlet 过滤链
     * @throws ServletException 下游过滤链处理失败时抛出
     * @throws IOException 下游处理或写入 JSON 响应失败时抛出
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // 线程可能被容器复用，进入请求前先清空上一请求残留的上下文。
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
            // 其余 API 必须有有效管理端会话；首次登录要求改密时只允许会话、改密和退出接口。
            ConsoleIdentity identity = auth.authenticate(cookie(request));
            if (identity == null) { reject(response, 401, "请先登录或会话已失效"); return; }
            if (identity.mustChangePassword() && !path.equals("/api/auth/session")
                    && !path.equals("/api/auth/password") && !path.equals("/api/auth/logout")) {
                reject(response, 403, "首次登录请先修改密码"); return;
            }
            // 非只读请求必须提交与当前会话对应的 CSRF 令牌。
            if (!safe(request.getMethod()) && !csrf(identity.csrfToken(), request.getHeader("X-AIC4J-CSRF"))) {
                reject(response, 403, "请求校验失败，请刷新页面后重试"); return;
            }
            // 身份通过校验后建立租户上下文，随后按 HTTP 方法和路径检查接口权限。
            ConsoleContext.set(identity); TenantContext.set(identity.workspaceTenantId());
            if (!permitted(identity, request.getMethod(), path)) { reject(response, 403, "当前账号没有操作权限"); return; }
            chain.doFilter(request, response);
        } finally { TenantContext.clear(); ConsoleContext.clear(); }
    }

    /**
     * 判断管理端身份是否允许调用指定接口。
     * 除会话相关接口外，要求工作区租户与身份租户一致，并根据路由映射和当前角色权限判断；
     * 技能、图执行等操作还会检查其依赖的读取权限。
     *
     * @param identity 从有效会话恢复的管理端身份
     * @param method HTTP 请求方法；HEAD 按 GET 的权限检查
     * @param path 请求路径
     * @return 所需权限及附加依赖均满足时为 true；路由未配置或无权访问时为 false
     */
    private boolean permitted(ConsoleIdentity identity, String method, String path) {
        if (("GET".equals(method) && (path.equals("/api/auth/session") || path.equals("/api/auth/workspaces")))
                || ("POST".equals(method) && (path.equals("/api/auth/logout") || path.equals("/api/auth/password")
                || path.equals("/api/auth/workspace")))) return true;
        // 非会话管理接口不能跨身份租户访问其他工作区。
        if (identity.workspaceTenantId() != identity.subjectTenantId()) return false;
        String mappedMethod = "HEAD".equals(method) ? "GET" : method;
        String required = PermissionRoutes.required(mappedMethod, path, identity.subjectTenantId() == 0);
        if (required == null) return false;
        java.util.Set<String> granted = permissions.effective(identity);
        // 知识问答会额外把选定的片段送给对话模型，拥有检索权的用户仍须能查看模型目的地。
        if ("/api/knowledge/qa".equals(path) && !granted.contains("tenant.models.read")) return false;
        if (required.startsWith("tenant.tools.") && !granted.contains("tenant.tools.read")) return false;
        if ("tenant.tools.bind".equals(required) && !granted.contains("tenant.agents.write")) return false;
        if (path.matches("/api/agents/[0-9]+/plugins(/[0-9]+)?")) {
            if (!granted.contains("tenant.tools.read")) return false;
            if (!"GET".equals(mappedMethod) && !granted.contains("tenant.tools.bind")) return false;
            if (("POST".equals(mappedMethod) || "PUT".equals(mappedMethod)) && !granted.contains("tenant.tools.write"))
                return false;
        }
        if (path.matches("/api/access-keys/[0-9]+/tools")) {
            if (!granted.contains("tenant.tools.read") || !granted.contains("tenant.access.read")) return false;
            if ("PUT".equals(mappedMethod) && !granted.contains("tenant.access.write")) return false;
        }
        if (("tenant.skills.write".equals(required) || "tenant.skills.publish".equals(required))
                && !granted.contains("tenant.skills.read")) return false;
        if ("tenant.skills.run".equals(required) && (!granted.contains("tenant.skills.read")
                || !granted.contains("tenant.graph.run") || !granted.contains("tenant.agents.read")
                || !granted.contains("tenant.knowledge.read") || !granted.contains("tenant.memory.read"))) return false;
        // 自动导入版本的对外授权需要知识查看权限；修改还要求召回、凭据查看和知识维护权限。
        if (path.matches("/api/access-keys/[0-9]+/rag(/[0-9]+)?")) {
            if (!granted.contains("tenant.knowledge.read") || !granted.contains("tenant.access.read")) return false;
            if ("PUT".equals(mappedMethod) && (!granted.contains("tenant.knowledge.write")
                    || !granted.contains("tenant.knowledge.recall"))) return false;
        }
        if (path.startsWith("/api/knowledge/rag/") && !granted.contains("tenant.knowledge.read")) return false;
        // 查看和修改技能挂载或第三方授权时，还必须具有技能查看权限。
        if ((path.matches("/api/agents/[0-9]+/skills(/[0-9]+)?") || path.matches("/api/access-keys/[0-9]+/skills"))
                && !granted.contains("tenant.skills.read")) return false;
        // 图执行结果和检查点可能包含知识片段、长期记忆及历史绑定，必须同时获得两类查看权限。
        if ("tenant.graph.run".equals(required) && (!granted.contains("tenant.knowledge.read")
                || !granted.contains("tenant.memory.read"))) return false;
        return granted.contains(required);
    }

    /**
     * 判断请求是否为无需 CSRF 写操作校验的只读方法。
     *
     * @param method HTTP 请求方法
     * @return GET、HEAD 或 OPTIONS 时为 true
     */
    private boolean safe(String method) { return "GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method); }
    /**
     * 校验请求头中的 CSRF 令牌是否与当前会话中的令牌一致。
     *
     * @param expected 会话保存的预期令牌
     * @param supplied 客户端请求头提供的令牌
     * @return 两者均非空且字节内容一致时为 true
     */
    private boolean csrf(String expected, String supplied) {
        return expected != null && supplied != null && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8));
    }
    /**
     * 从请求 Cookie 中读取管理端会话令牌。
     *
     * @param request 当前 HTTP 请求
     * @return aic4j_session 的值；没有该 Cookie 时返回 null
     */
    private String cookie(HttpServletRequest request) {
        if (request.getCookies() != null) for (Cookie item : request.getCookies())
            if ("aic4j_session".equals(item.getName())) return item.getValue();
        return null;
    }
    /**
     * 以 UTF-8 JSON 格式返回鉴权失败信息。
     *
     * @param response 当前 HTTP 响应
     * @param code 要返回的 HTTP 状态码
     * @param message 面向调用方的错误说明
     * @throws IOException 写入响应内容失败时抛出
     */
    private void reject(HttpServletResponse response, int code, String message) throws IOException {
        response.setStatus(code); response.setCharacterEncoding("UTF-8"); response.setContentType("application/json");
        json.writeValue(response.getWriter(), Map.of("message", message));
    }
}
