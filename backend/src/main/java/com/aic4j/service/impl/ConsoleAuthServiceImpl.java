package com.aic4j.service.impl;

import com.aic4j.entity.AdminSession;
import com.aic4j.entity.AdminUser;
import com.aic4j.entity.Tenant;
import com.aic4j.mapper.AdminSessionMapper;
import com.aic4j.mapper.AdminUserMapper;
import com.aic4j.mapper.TenantMapper;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.security.SecretCipher;
import com.aic4j.service.ConsoleAuthService;
import com.aic4j.service.ConsoleAccessDeniedException;
import com.aic4j.service.PermissionService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 会话使用随机令牌与数据库哈希，账号状态变化即时生效。 */
@Service
public class ConsoleAuthServiceImpl implements ConsoleAuthService {
    private final AdminUserMapper users;
    private final AdminSessionMapper sessions;
    private final TenantMapper tenants;
    private final PermissionService permissions;
    private final SecureRandom random = new SecureRandom();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    private String dummyHash;
    @Value("${AIC4J_BOOTSTRAP_PASSWORD:}") private String bootstrapPassword;
    @Value("${app.security.initial-admin-file:./data/initial-admin.txt}") private String initialAdminFile;

    public ConsoleAuthServiceImpl(AdminUserMapper users, AdminSessionMapper sessions, TenantMapper tenants, PermissionService permissions) {
        this.users = users; this.sessions = sessions; this.tenants = tenants; this.permissions = permissions;
    }

    /** 首次启动由部署者提供随机初始密码，系统不内置默认密码。 */
    @PostConstruct
    public void bootstrap() {
        dummyHash = encoder.encode(randomToken());
        if (users.selectCount(null) != 0) return;
        Path generatedFile = null;
        if (bootstrapPassword == null || bootstrapPassword.isBlank()) {
            bootstrapPassword = randomToken();
            generatedFile = writeInitialPassword(bootstrapPassword);
        }
        validatePassword(bootstrapPassword);
        AdminUser item = new AdminUser();
        item.tenantId = 0L; item.username = "admin"; item.passwordHash = encoder.encode(bootstrapPassword);
        item.roleName = "PLATFORM_ADMIN"; item.enabled = true; item.mustChangePassword = true;
        item.credentialVersion = 1; item.failedAttempts = 0; item.createdAt = LocalDateTime.now();
        try { users.insert(item); }
        catch (RuntimeException error) {
            if (generatedFile != null) try { Files.deleteIfExists(generatedFile); } catch (Exception ignored) { }
            throw error;
        }
        bootstrapPassword = null;
    }

    private Path writeInitialPassword(String password) {
        Path path = Path.of(initialAdminFile).toAbsolutePath().normalize();
        try {
            Files.createDirectories(path.getParent());
            Files.createFile(path);
            try {
                SecretCipher.restrictAccess(path);
                Files.writeString(path, "账号：admin\n初始密码：" + password + "\n首次登录必须修改密码。\n",
                        StandardCharsets.UTF_8, StandardOpenOption.TRUNCATE_EXISTING);
            } catch (Exception error) {
                Files.deleteIfExists(path); throw error;
            }
            return path;
        } catch (Exception error) {
            throw new IllegalStateException("无法安全创建初始管理员凭据文件，请检查文件是否存在及目录权限", error);
        }
    }

    @Transactional
    public LoginResult login(String tenantCode, String username, String password) {
        return login(tenantCode, username, password, null);
    }

    @Transactional
    public LoginResult login(String tenantCode, String username, String password, String loginType) {
        String code = tenantCode == null ? "" : tenantCode.trim().toLowerCase(Locale.ROOT);
        if (code.length() > 64 || username == null || username.trim().length() > 80
                || password == null || password.getBytes(StandardCharsets.UTF_8).length > 72) return null;
        long tenantId = 0L;
        if (!code.isEmpty()) {
            Tenant tenant = tenants.selectOne(new QueryWrapper<Tenant>().eq("code", code));
            if (tenant == null || !Boolean.TRUE.equals(tenant.enabled)) {
                encoder.matches(password == null ? "" : password, dummyHash);
                return null;
            }
            tenantId = tenant.id;
        }
        AdminUser user = users.selectOne(new QueryWrapper<AdminUser>()
                .eq("tenant_id", tenantId).eq("username", username == null ? "" : username.trim())
                .last("FOR UPDATE"));
        if (user == null) {
            encoder.matches(password == null ? "" : password, dummyHash);
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        boolean valid = encoder.matches(password == null ? "" : password, user.passwordHash);
        if (!Boolean.TRUE.equals(user.enabled) || (user.lockedUntil != null && user.lockedUntil.isAfter(now))) return null;
        if (!valid) {
            int failures = user.failedAttempts == null ? 1 : user.failedAttempts + 1;
            user.failedAttempts = failures;
            if (failures >= 5) { user.lockedUntil = now.plusMinutes(10); user.failedAttempts = 0; }
            users.updateById(user);
            return null;
        }
        if (!loginTypeMatches(loginType, tenantId, user.roleName)) return null;
        user.failedAttempts = 0; user.lockedUntil = null; users.updateById(user);
        String token = randomToken();
        AdminSession session = new AdminSession();
        session.id = hash(token); session.userId = user.id; session.credentialVersion = user.credentialVersion;
        // 平台主体固定平台工作区，不能进入租户业务工作区。
        session.workspaceTenantId = tenantId; session.csrfToken = randomToken();
        session.createdAt = now; session.expiresAt = now.plusHours(8); sessions.insert(session);
        return new LoginResult(token, identity(user, session));
    }

    public ConsoleIdentity authenticate(String token) {
        if (token == null || token.length() < 32 || token.length() > 150) return null;
        AdminSession session = sessions.selectById(hash(token));
        if (session == null || !session.expiresAt.isAfter(LocalDateTime.now())) return null;
        AdminUser user = users.selectById(session.userId);
        if (user == null || !Boolean.TRUE.equals(user.enabled)
                || !Objects.equals(user.credentialVersion, session.credentialVersion)
                || !active(user.tenantId)) return null;
        if (user.tenantId == 0 && !List.of("PLATFORM_ADMIN", "PLATFORM_MEMBER").contains(user.roleName)) return null;
        if (user.tenantId != 0 && !List.of("TENANT_ADMIN", "TENANT_MEMBER").contains(user.roleName)) return null;
        return identity(user, session);
    }

    public Map<String, Object> view(ConsoleIdentity identity) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("userId", identity.userId()); result.put("username", identity.username());
        result.put("role", identity.role()); result.put("subjectTenantId", identity.subjectTenantId());
        result.put("workspaceTenantId", identity.workspaceTenantId());
        Tenant workspace = identity.workspaceTenantId() == 0 ? null : tenants.selectById(identity.workspaceTenantId());
        result.put("workspaceName", workspace == null ? "平台工作区" : workspace.name);
        result.put("mustChangePassword", identity.mustChangePassword()); result.put("csrfToken", identity.csrfToken());
        result.put("permissions", permissions.effective(identity));
        return result;
    }

    public void logout(ConsoleIdentity identity) { sessions.deleteById(identity.sessionHash()); }

    @Transactional
    public void changePassword(ConsoleIdentity identity, String oldPassword, String newPassword) {
        AdminUser user = users.selectOne(new QueryWrapper<AdminUser>().eq("id", identity.userId()).last("FOR UPDATE"));
        if (user == null || !encoder.matches(oldPassword == null ? "" : oldPassword, user.passwordHash))
            throw new SecurityException("当前密码不正确");
        validatePassword(newPassword);
        if (encoder.matches(newPassword, user.passwordHash)) throw new IllegalArgumentException("新密码不能与原密码相同");
        user.passwordHash = encoder.encode(newPassword); user.mustChangePassword = false;
        user.credentialVersion = user.credentialVersion + 1; users.updateById(user);
        sessions.delete(new QueryWrapper<AdminSession>().eq("user_id", user.id));
    }

    public void selectWorkspace(ConsoleIdentity identity, long tenantId) {
        if (tenantId != identity.subjectTenantId()) throw new ConsoleAccessDeniedException("不能切换到其他身份平面或租户");
        AdminSession session = sessions.selectById(identity.sessionHash());
        if (session == null) throw new SecurityException("登录已失效");
        session.workspaceTenantId = tenantId; sessions.updateById(session);
    }

    public static void validatePassword(String password) {
        if (password == null || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new IllegalArgumentException("密码至少 12 个字符，UTF-8 长度不能超过 72 字节");
    }

    private boolean active(long tenantId) {
        if (tenantId == 0) return true;
        if (tenantId < 0) return false;
        Tenant tenant = tenants.selectById(tenantId);
        return tenant != null && Boolean.TRUE.equals(tenant.enabled);
    }
    private ConsoleIdentity identity(AdminUser user, AdminSession session) {
        return new ConsoleIdentity(user.id, user.tenantId, user.tenantId, user.username,
                user.roleName, Boolean.TRUE.equals(user.mustChangePassword), session.id, session.csrfToken);
    }
    private boolean loginTypeMatches(String requested, long tenantId, String role) {
        if (requested == null || requested.isBlank()) return true;
        if ("PLATFORM".equals(requested)) return tenantId == 0 && role.startsWith("PLATFORM_");
        if ("TENANT_ADMIN".equals(requested)) return tenantId > 0 && "TENANT_ADMIN".equals(role);
        if ("TENANT_MEMBER".equals(requested)) return tenantId > 0 && "TENANT_MEMBER".equals(role);
        return false;
    }
    private String randomToken() {
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception error) { throw new IllegalStateException("无法验证登录会话", error); }
    }
}
