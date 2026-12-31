package com.aic4j.service.impl.access;

import com.aic4j.config.DatabaseStartup;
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

/**
 * 管理端登录与会话服务：验证租户账号、创建会话并在每次认证时检查账号和租户状态。
 * 初始平台账号由首次启动过程创建，登录密码采用 BCrypt 保存，会话在数据库中保存令牌摘要。
 */
@Service
public class ConsoleAuthServiceImpl implements ConsoleAuthService {
    private final AdminUserMapper users;
    private final AdminSessionMapper sessions;
    private final TenantMapper tenants;
    private final PermissionService permissions;
    private final DatabaseStartup startup;
    private final SecureRandom random = new SecureRandom();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    private String dummyHash;
    @Value("${AIC4J_BOOTSTRAP_PASSWORD:}") private String bootstrapPassword;
    @Value("${app.security.initial-admin-file:./data/initial-admin.txt}") private String initialAdminFile;

    /**
     * 注入账号、会话、租户数据访问接口和权限服务。
     *
     * @param users 管理端账号数据访问接口
     * @param sessions 管理端会话数据访问接口
     * @param tenants 租户基本信息数据访问接口
     * @param permissions 查询当前账号有效权限的服务
     * @param startup 生产启动不能创建平台账号或写入初始口令文件
     */
    public ConsoleAuthServiceImpl(AdminUserMapper users, AdminSessionMapper sessions, TenantMapper tenants,
            PermissionService permissions, DatabaseStartup startup) {
        this.startup = startup;
        this.users = users; this.sessions = sessions; this.tenants = tenants; this.permissions = permissions;
    }

    /**
     * 没有任何管理账号时初始化平台管理员，并要求首次登录修改密码。
     * 若未配置初始密码，则生成随机密码并写入受限文件；已有账号时跳过创建。
     */
    @PostConstruct
    public void bootstrap() {
        dummyHash = encoder.encode(randomToken());
        if (startup.validationOnly()) {
            // 已有账号的启用状态由管理员决定，生产重启绝不能重置账号或凭据。
            if (users.selectCount(new QueryWrapper<AdminUser>().eq("tenant_id", 0).eq("role_name", "PLATFORM_ADMIN")) == 0) {
                throw new IllegalStateException("未找到平台管理员，请先检查目标数据库和初始账号");
            }
            return;
        }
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

    /**
     * 创建仅用于首次启动的管理员凭据文件，并设置文件访问权限。
     * 文件创建或写入失败时抛出异常，写入过程中失败会清理刚创建的文件。
     *
     * @param password 本次生成的初始平台管理员密码
     * @return 凭据文件的规范化绝对路径
     * @throws IllegalStateException 文件已存在、权限设置或写入失败时抛出
     */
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

    /**
     * 验证租户和账号密码并创建会话，不额外限定登录身份类型。
     *
     * @param tenantCode 租户编码；空值表示平台账号
     * @param username 登录账号
     * @param password 用户输入的密码
     * @return 登录成功时返回会话令牌与身份；认证失败时返回 null
     */
    @Transactional
    public LoginResult login(String tenantCode, String username, String password) {
        return login(tenantCode, username, password, null);
    }

    /**
     * 验证租户、账号密码与所选登录类型，成功后创建有效期为 8 小时的管理端会话。
     * 连续 5 次密码错误会锁定账号 10 分钟；账号或租户不可用时不创建会话。
     *
     * @param tenantCode 租户编码；空值表示平台账号
     * @param username 登录账号
     * @param password 用户输入的密码
     * @param loginType 可选的登录身份类型，用于核对平台、租户管理员或成员入口
     * @return 登录成功时返回会话令牌与身份；条件不满足时返回 null
     */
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
        // 在事务中锁定账号，防止并发登录时失败次数及锁定状态被相互覆盖。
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
        // 错误密码累计到五次后暂时锁定；成功登录会清除失败计数和锁定时间。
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

    /**
     * 根据会话令牌恢复管理端身份，并实时校验会话有效期、账号状态、凭据版本和租户状态。
     *
     * @param token 客户端提供的原始会话令牌
     * @return 通过校验的身份；令牌无效、已过期或账号不可用时返回 null
     */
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

    /**
     * 组装当前账号、身份范围、工作区、首次改密状态、CSRF 值和实时有效权限。
     *
     * @param identity 已认证的管理端身份
     * @return 管理端会话视图，不包含会话令牌明文或密码摘要
     */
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

    /**
     * 删除当前身份对应的服务端登录会话。
     *
     * @param identity 包含当前会话摘要的已认证身份
     */
    public void logout(ConsoleIdentity identity) { sessions.deleteById(identity.sessionHash()); }

    /**
     * 锁定账号并校验旧密码，新密码通过长度要求且不能与旧密码相同。
     * 修改后清除首次改密标记、更新凭据版本并删除该账号所有旧会话。
     *
     * @param identity 当前已认证的管理端身份
     * @param oldPassword 当前密码
     * @param newPassword 符合密码策略的新密码
     */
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

    /**
     * 更新会话工作区；只能选择当前身份所属的权限范围，不能切换到其他租户或平台。
     *
     * @param identity 当前已认证的管理端身份
     * @param tenantId 目标工作区租户标识
     */
    public void selectWorkspace(ConsoleIdentity identity, long tenantId) {
        if (tenantId != identity.subjectTenantId()) throw new ConsoleAccessDeniedException("不能切换到其他身份平面或租户");
        AdminSession session = sessions.selectById(identity.sessionHash());
        if (session == null) throw new SecurityException("登录已失效");
        session.workspaceTenantId = tenantId; sessions.updateById(session);
    }

    /**
     * 检查密码至少 12 个字符且 UTF-8 编码长度不超过 72 字节。
     *
     * @param password 待校验的登录密码
     * @throws IllegalArgumentException 密码为空、过短或编码后过长时抛出
     */
    public static void validatePassword(String password) {
        if (password == null || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new IllegalArgumentException("密码至少 12 个字符，UTF-8 长度不能超过 72 字节");
    }

    /**
     * 检查账号所属范围是否可用；平台范围为 0，其他范围要求租户存在且已启用。
     *
     * @param tenantId 账号所属租户标识
     * @return 平台范围或启用租户返回 true
     */
    private boolean active(long tenantId) {
        if (tenantId == 0) return true;
        if (tenantId < 0) return false;
        Tenant tenant = tenants.selectById(tenantId);
        return tenant != null && Boolean.TRUE.equals(tenant.enabled);
    }
    /**
     * 从账号和会话记录组装当前身份，工作区限制在账号所属范围。
     *
     * @param user 已核验的管理端账号
     * @param session 已核验的登录会话
     * @return 包含账号、租户、角色、会话摘要和 CSRF 值的身份对象
     */
    private ConsoleIdentity identity(AdminUser user, AdminSession session) {
        return new ConsoleIdentity(user.id, user.tenantId, user.tenantId, user.username,
                user.roleName, Boolean.TRUE.equals(user.mustChangePassword), session.id, session.csrfToken);
    }
    /**
     * 检查登录页面选择的身份类型是否与账号实际租户范围和角色一致。
     * 没有指定登录类型时兼容旧请求。
     *
     * @param requested 可选的 PLATFORM、TENANT_ADMIN 或 TENANT_MEMBER 登录类型
     * @param tenantId 账号所属租户标识
     * @param role 账号实际角色类型
     * @return 未指定类型或类型与账号匹配时为 true
     */
    private boolean loginTypeMatches(String requested, long tenantId, String role) {
        if (requested == null || requested.isBlank()) return true;
        if ("PLATFORM".equals(requested)) return tenantId == 0 && role.startsWith("PLATFORM_");
        if ("TENANT_ADMIN".equals(requested)) return tenantId > 0 && "TENANT_ADMIN".equals(role);
        if ("TENANT_MEMBER".equals(requested)) return tenantId > 0 && "TENANT_MEMBER".equals(role);
        return false;
    }
    /**
     * 生成管理端会话使用的随机令牌文本。
     *
     * @return 使用 URL 安全 Base64 编码的随机令牌
     */
    private String randomToken() {
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    /**
     * 计算会话令牌摘要，用于服务端保存和匹配。
     *
     * @param value 原始会话令牌
     * @return SHA-256 十六进制摘要
     */
    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception error) { throw new IllegalStateException("无法验证登录会话", error); }
    }
}
