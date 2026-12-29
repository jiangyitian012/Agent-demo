package com.aic4j.controller.auth;

import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.service.ConsoleAuthService;
import com.aic4j.service.TenantManagementService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.Map;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** 管理端登录和当前主体接口。 */
@RestController
@RequestMapping("/api/auth")
public class ConsoleAuthController {
    private final ConsoleAuthService auth;
    private final TenantManagementService tenants;
    /**
     * 注入管理端认证服务及工作区查询服务。
     * @param auth 管理端登录和会话认证服务。
     * @param tenants 租户及管理端成员管理服务。
     */
    public ConsoleAuthController(ConsoleAuthService auth, TenantManagementService tenants) { this.auth = auth; this.tenants = tenants; }
    /**
     * 管理端登录请求。
     *
     * @param tenantCode 租户编码；平台登录使用平台范围
     * @param username 登录账号
     * @param password 登录密码
     * @param loginType 请求的登录身份类型
     */
    public record LoginRequest(String tenantCode, String username, String password, String loginType) {}
    /**
     * 管理端修改当前账号密码的请求。
     *
     * @param oldPassword 当前密码
     * @param newPassword 符合密码策略的新密码
     */
    public record PasswordRequest(String oldPassword, String newPassword) {}
    /**
     * 请求选择当前身份可访问的工作区。
     *
     * @param tenantId 目标工作区租户标识
     */
    public record WorkspaceRequest(Long tenantId) {}

    /**
     * 校验登录信息并创建管理端会话，将会话令牌写入 HttpOnly Cookie。
     * 接口映射：POST /api/auth/login。
     *
     * @param input 租户编码、账号、密码及登录身份类型
     * @param request 当前 HTTP 请求，用于决定 Cookie 是否设置 Secure
     * @return 当前身份视图及有效期八小时的会话 Cookie
     */
    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest input, HttpServletRequest request) {
        ConsoleAuthService.LoginResult result = auth.login(input.tenantCode(), input.username(), input.password(), input.loginType());
        if (result == null) throw new SecurityException("账号或密码错误，或账号暂不可用");
        ResponseCookie cookie = cookie(result.token(), request.isSecure(), Duration.ofHours(8));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie.toString()).body(auth.view(result.identity()));
    }

    /**
     * 读取当前已认证的管理端身份、权限及会话信息。
     * 接口映射：GET /api/auth/session。该入口将请求参数交给 auth.view() 处理。
     *
     * @return 不包含会话令牌明文的当前身份视图
     */
    @GetMapping("/session")
    public Map<String, Object> session() { return auth.view(ConsoleContext.require()); }

    /**
     * 查询工作区列表。
     * 接口映射：GET /api/auth/workspaces。该入口将请求参数交给 tenants.workspaces() 处理。
     *
     * @return 当前身份可进入的工作区列表
     */
    @GetMapping("/workspaces")
    public List<Map<String, Object>> workspaces() { return tenants.workspaces(); }

    /**
     * 删除当前服务端会话，并通过过期 Cookie 清除浏览器会话。
     * 接口映射：POST /api/auth/logout。
     *
     * @param request 当前 HTTP 请求，用于决定 Cookie 是否设置 Secure
     * @return 204 响应和已过期的会话 Cookie
     */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        auth.logout(ConsoleContext.require());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", request.isSecure(), Duration.ZERO).toString()).build();
    }

    /**
     * 校验旧密码并修改当前账号密码；成功后清除浏览器会话。
     * 接口映射：POST /api/auth/password。
     *
     * @param input 旧密码和新密码
     * @param request 当前 HTTP 请求，用于决定 Cookie 是否设置 Secure
     * @return 204 响应和已过期的会话 Cookie
     */
    @PostMapping("/password")
    public ResponseEntity<Void> password(@RequestBody PasswordRequest input, HttpServletRequest request) {
        auth.changePassword(ConsoleContext.require(), input.oldPassword(), input.newPassword());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", request.isSecure(), Duration.ZERO).toString()).build();
    }

    /**
     * 校验目标工作区标识并交由认证服务检查当前身份是否可选择。
     * 接口映射：POST /api/auth/workspace。
     *
     * @param input 目标工作区租户标识
     */
    @PostMapping("/workspace")
    public void workspace(@RequestBody WorkspaceRequest input) {
        if (input.tenantId() == null) throw new IllegalArgumentException("请选择工作区");
        auth.selectWorkspace(ConsoleContext.require(), input.tenantId());
    }

    /**
     * 构造管理端会话 Cookie：HttpOnly 禁止浏览器脚本读取，SameSite 为 Strict，作用路径为 /api。
     *
     * @param token 会话令牌；退出时传入空字符串
     * @param secure 是否设置 Secure 标记
     * @param age Cookie 有效时长；退出时为零
     * @return 构造后的响应 Cookie
     */
    private ResponseCookie cookie(String token, boolean secure, Duration age) {
        return ResponseCookie.from("aic4j_session", token).httpOnly(true).secure(secure)
                .sameSite("Strict").path("/api").maxAge(age).build();
    }
}
