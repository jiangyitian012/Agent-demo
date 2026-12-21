package com.aic4j.service.impl;

import com.aic4j.entity.AdminSession;
import com.aic4j.entity.AdminUser;
import com.aic4j.entity.SecurityAudit;
import com.aic4j.entity.Tenant;
import com.aic4j.mapper.AdminSessionMapper;
import com.aic4j.mapper.AdminUserMapper;
import com.aic4j.mapper.SecurityAuditMapper;
import com.aic4j.mapper.TenantMapper;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.service.TenantManagementService;
import com.aic4j.service.ConsoleAccessDeniedException;
import com.aic4j.service.PermissionService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 平台创建租户，租户管理员仅维护本租户普通成员。 */
@Service
public class TenantManagementServiceImpl implements TenantManagementService {
    private final TenantMapper tenants;
    private final AdminUserMapper users;
    private final AdminSessionMapper sessions;
    private final SecurityAuditMapper audits;
    private final PermissionService permissions;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    public TenantManagementServiceImpl(TenantMapper tenants, AdminUserMapper users,
            AdminSessionMapper sessions, SecurityAuditMapper audits, PermissionService permissions) {
        this.tenants = tenants; this.users = users; this.sessions = sessions; this.audits = audits;
        this.permissions = permissions;
    }

    public List<Map<String, Object>> workspaces() {
        ConsoleIdentity actor = ConsoleContext.require();
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        if (actor.subjectTenantId() == 0) {
            result.add(Map.of("id", 0, "name", "平台工作区", "code", "platform"));
        } else {
            Tenant tenant = tenants.selectById(actor.subjectTenantId());
            if (tenant != null && Boolean.TRUE.equals(tenant.enabled)) result.add(view(tenant));
        }
        return result;
    }

    public List<Map<String, Object>> tenants() {
        require("platform.tenants.read");
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Tenant item : tenants.selectList(new QueryWrapper<Tenant>().orderByAsc("id"))) result.add(view(item));
        return result;
    }

    @Transactional
    public Map<String, Object> createTenant(String code, String name, String admin, String password) {
        require("platform.tenants.write");
        String normalized = code == null ? "" : code.trim().toLowerCase(Locale.ROOT);
        if (!normalized.matches("[a-z][a-z0-9_-]{1,63}") || "platform".equals(normalized))
            throw new IllegalArgumentException("租户编码须以字母开头，仅包含字母、数字、下划线或短横线");
        if (name == null || name.isBlank() || name.trim().length() > 120) throw new IllegalArgumentException("租户名称无效");
        if (tenants.selectCount(new QueryWrapper<Tenant>().eq("code", normalized)) > 0)
            throw new IllegalArgumentException("租户编码已存在");
        Tenant tenant = new Tenant(); tenant.code = normalized; tenant.name = name.trim();
        tenant.enabled = true; tenant.createdAt = LocalDateTime.now(); tenants.insert(tenant);
        permissions.initializeTenant(tenant.id);
        createUser(tenant.id, admin, password, "TENANT_ADMIN");
        audit("TENANT_CREATE", tenant.id, tenant.id);
        return view(tenant);
    }

    @Transactional
    public void setTenantEnabled(long id, boolean enabled) {
        require("platform.tenants.write");
        Tenant tenant = tenants.selectOne(new QueryWrapper<Tenant>().eq("id", id).last("FOR UPDATE"));
        if (tenant == null) throw new IllegalArgumentException("租户不存在");
        tenant.enabled = enabled; tenants.updateById(tenant); audit(enabled ? "TENANT_ENABLE" : "TENANT_DISABLE", id, id);
    }

    public List<Map<String, Object>> tenantAdmins(long tenantId) {
        require("platform.tenants.admin");
        if (tenants.selectById(tenantId) == null) throw new IllegalArgumentException("租户不存在");
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (AdminUser item : users.selectList(new QueryWrapper<AdminUser>().eq("tenant_id", tenantId)
                .eq("role_name", "TENANT_ADMIN").orderByAsc("id"))) result.add(view(item));
        return result;
    }

    @Transactional
    public Map<String, Object> createTenantAdmin(long tenantId, String username, String password) {
        require("platform.tenants.admin"); lockScope(tenantId);
        AdminUser user = createUser(tenantId, username, password, "TENANT_ADMIN");
        audit("TENANT_ADMIN_CREATE", tenantId, user.id); return view(user);
    }

    @Transactional
    public void setTenantAdminEnabled(long tenantId, long userId, boolean enabled) {
        require("platform.tenants.admin"); lockScope(tenantId);
        AdminUser user = tenantAdmin(tenantId, userId);
        if (!enabled && Boolean.TRUE.equals(user.enabled) && users.selectCount(new QueryWrapper<AdminUser>()
                .eq("tenant_id", tenantId).eq("role_name", "TENANT_ADMIN").eq("enabled", true)) <= 1)
            throw new IllegalArgumentException("必须保留至少一个启用的租户管理员");
        user.enabled = enabled; user.credentialVersion = user.credentialVersion + 1; users.updateById(user);
        sessions.delete(new QueryWrapper<AdminSession>().eq("user_id", user.id));
        audit(enabled ? "TENANT_ADMIN_ENABLE" : "TENANT_ADMIN_DISABLE", tenantId, userId);
    }

    @Transactional
    public void resetTenantAdminPassword(long tenantId, long userId, String password) {
        require("platform.tenants.admin"); lockScope(tenantId);
        AdminUser user = tenantAdmin(tenantId, userId); ConsoleAuthServiceImpl.validatePassword(password);
        user.passwordHash = encoder.encode(password); user.mustChangePassword = true; user.failedAttempts = 0;
        user.lockedUntil = null; user.credentialVersion = user.credentialVersion + 1; users.updateById(user);
        sessions.delete(new QueryWrapper<AdminSession>().eq("user_id", user.id));
        audit("TENANT_ADMIN_PASSWORD_RESET", tenantId, userId);
    }

    private AdminUser tenantAdmin(long tenantId, long userId) {
        AdminUser user = users.selectOne(new QueryWrapper<AdminUser>().eq("tenant_id", tenantId).eq("id", userId)
                .eq("role_name", "TENANT_ADMIN").last("FOR UPDATE"));
        if (user == null) throw new IllegalArgumentException("租户管理员不存在");
        return user;
    }

    public List<Map<String, Object>> members() {
        ConsoleIdentity actor = requireMemberAdmin("read");
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (AdminUser user : users.selectList(new QueryWrapper<AdminUser>()
                .eq("tenant_id", actor.workspaceTenantId()).orderByAsc("id"))) result.add(view(user));
        return result;
    }

    @Transactional
    public Map<String, Object> createMember(String username, String password, String role) {
        ConsoleIdentity actor = requireMemberAdmin("write");
        String selected = actor.subjectTenantId() == 0 ? "PLATFORM_MEMBER" : "TENANT_MEMBER";
        if (role != null && !selected.equals(role)) throw new ConsoleAccessDeniedException("只能创建本范围的普通成员");
        AdminUser user = createUser(actor.workspaceTenantId(), username, password, selected);
        audit("USER_CREATE", actor.workspaceTenantId(), user.id);
        return view(user);
    }

    @Transactional
    public void setMemberEnabled(long id, boolean enabled) {
        ConsoleIdentity actor = requireMemberAdmin("write");
        lockScope(actor.workspaceTenantId());
        AdminUser user = manageable(actor, id);
        if (!enabled && user.id == actor.userId()) throw new IllegalArgumentException("不能停用当前账号");
        if (!enabled && ("TENANT_ADMIN".equals(user.roleName) || "PLATFORM_ADMIN".equals(user.roleName))) {
            long count = users.selectCount(new QueryWrapper<AdminUser>().eq("tenant_id", user.tenantId)
                    .eq("role_name", user.roleName).eq("enabled", true));
            if (count <= 1) throw new IllegalArgumentException("必须保留至少一个启用的管理员");
        }
        user.enabled = enabled; user.credentialVersion = user.credentialVersion + 1; users.updateById(user);
        sessions.delete(new QueryWrapper<AdminSession>().eq("user_id", user.id));
        audit(enabled ? "USER_ENABLE" : "USER_DISABLE", user.tenantId, user.id);
    }

    @Transactional
    public void resetPassword(long id, String password) {
        ConsoleIdentity actor = requireMemberAdmin("write");
        AdminUser user = manageable(actor, id);
        if (user.id == actor.userId()) throw new IllegalArgumentException("请在个人设置中修改当前密码");
        ConsoleAuthServiceImpl.validatePassword(password);
        user.passwordHash = encoder.encode(password); user.mustChangePassword = true;
        user.failedAttempts = 0; user.lockedUntil = null; user.credentialVersion = user.credentialVersion + 1;
        users.updateById(user); sessions.delete(new QueryWrapper<AdminSession>().eq("user_id", user.id));
        audit("USER_PASSWORD_RESET", user.tenantId, user.id);
    }

    private AdminUser createUser(long tenantId, String username, String password, String role) {
        String name = username == null ? "" : username.trim();
        if (!name.matches("[A-Za-z0-9_@.-]{2,80}")) throw new IllegalArgumentException("账号名称格式无效");
        ConsoleAuthServiceImpl.validatePassword(password);
        if (users.selectCount(new QueryWrapper<AdminUser>().eq("tenant_id", tenantId).eq("username", name)) > 0)
            throw new IllegalArgumentException("该租户下账号已存在");
        AdminUser user = new AdminUser(); user.tenantId = tenantId; user.username = name;
        user.passwordHash = encoder.encode(password); user.roleName = role; user.enabled = true;
        user.mustChangePassword = true; user.credentialVersion = 1; user.failedAttempts = 0;
        user.createdAt = LocalDateTime.now(); users.insert(user); return user;
    }
    private AdminUser manageable(ConsoleIdentity actor, long id) {
        AdminUser user = users.selectOne(new QueryWrapper<AdminUser>().eq("id", id)
                .eq("tenant_id", actor.workspaceTenantId()).last("FOR UPDATE"));
        if (user == null) throw new IllegalArgumentException("账号不存在或无权访问");
        String ordinary = actor.subjectTenantId() == 0 ? "PLATFORM_MEMBER" : "TENANT_MEMBER";
        if (!ordinary.equals(user.roleName)) throw new ConsoleAccessDeniedException("只能管理本范围普通成员");
        return user;
    }
    private void lockScope(long tenantId) {
        if (tenantId == 0) {
            users.selectOne(new QueryWrapper<AdminUser>().eq("tenant_id", 0).eq("role_name", "PLATFORM_ADMIN")
                    .orderByAsc("id").last("LIMIT 1 FOR UPDATE"));
        } else {
            Tenant tenant = tenants.selectOne(new QueryWrapper<Tenant>().eq("id", tenantId).last("FOR UPDATE"));
            if (tenant == null || !Boolean.TRUE.equals(tenant.enabled)) throw new ConsoleAccessDeniedException("租户不可用");
        }
    }
    private ConsoleIdentity requireMemberAdmin(String action) {
        ConsoleIdentity actor = ConsoleContext.require();
        require((actor.subjectTenantId() == 0 ? "platform.members." : "tenant.members.") + action);
        return actor;
    }
    private void require(String code) {
        ConsoleIdentity actor = ConsoleContext.require();
        if (!permissions.effective(actor).contains(code)) throw new ConsoleAccessDeniedException("当前账号没有操作权限");
    }
    private void audit(String action, long tenantId, long targetId) {
        ConsoleIdentity actor = ConsoleContext.require(); SecurityAudit event = new SecurityAudit();
        event.operatorId = actor.userId(); event.subjectTenantId = actor.subjectTenantId();
        event.targetTenantId = tenantId; event.targetId = targetId; event.action = action;
        event.createdAt = LocalDateTime.now(); audits.insert(event);
    }
    private Map<String, Object> view(Tenant item) {
        return Map.of("id", item.id, "name", item.name, "code", item.code, "enabled", item.enabled);
    }
    private Map<String, Object> view(AdminUser item) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("id", item.id); result.put("username", item.username); result.put("role", item.roleName);
        result.put("enabled", item.enabled); result.put("mustChangePassword", item.mustChangePassword);
        result.put("createdAt", item.createdAt); return result;
    }
}
