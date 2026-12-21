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
    public ConsoleAuthController(ConsoleAuthService auth, TenantManagementService tenants) { this.auth = auth; this.tenants = tenants; }
    public record LoginRequest(String tenantCode, String username, String password, String loginType) {}
    public record PasswordRequest(String oldPassword, String newPassword) {}
    public record WorkspaceRequest(Long tenantId) {}

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest input, HttpServletRequest request) {
        ConsoleAuthService.LoginResult result = auth.login(input.tenantCode(), input.username(), input.password(), input.loginType());
        if (result == null) throw new SecurityException("账号或密码错误，或账号暂不可用");
        ResponseCookie cookie = cookie(result.token(), request.isSecure(), Duration.ofHours(8));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie.toString()).body(auth.view(result.identity()));
    }

    @GetMapping("/session")
    public Map<String, Object> session() { return auth.view(ConsoleContext.require()); }

    @GetMapping("/workspaces")
    public List<Map<String, Object>> workspaces() { return tenants.workspaces(); }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        auth.logout(ConsoleContext.require());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", request.isSecure(), Duration.ZERO).toString()).build();
    }

    @PostMapping("/password")
    public ResponseEntity<Void> password(@RequestBody PasswordRequest input, HttpServletRequest request) {
        auth.changePassword(ConsoleContext.require(), input.oldPassword(), input.newPassword());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", request.isSecure(), Duration.ZERO).toString()).build();
    }

    @PostMapping("/workspace")
    public void workspace(@RequestBody WorkspaceRequest input) {
        if (input.tenantId() == null) throw new IllegalArgumentException("请选择工作区");
        auth.selectWorkspace(ConsoleContext.require(), input.tenantId());
    }

    private ResponseCookie cookie(String token, boolean secure, Duration age) {
        return ResponseCookie.from("aic4j_session", token).httpOnly(true).secure(secure)
                .sameSite("Strict").path("/api").maxAge(age).build();
    }
}
