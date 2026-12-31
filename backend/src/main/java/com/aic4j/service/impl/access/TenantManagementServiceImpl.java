package com.aic4j.service.impl.access;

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
    /**
     * 注入租户、账号、会话、审计和权限管理依赖。
     * @param tenants 租户主数据，停用时保留原有数据对应的数据访问接口。
     * @param users 平台与租户管理账号，保存密码哈希及凭据状态对应的数据访问接口。
     * @param sessions 管理端会话，仅保存会话令牌哈希对应的数据访问接口。
     * @param audits 租户与账号管理操作审计对应的数据访问接口。
     * @param permissions 计算角色、租户授权与有效权限的服务。
     */
    public TenantManagementServiceImpl(TenantMapper tenants, AdminUserMapper users,
            AdminSessionMapper sessions, SecurityAuditMapper audits, PermissionService permissions) {
        this.tenants = tenants; this.users = users; this.sessions = sessions; this.audits = audits;
        this.permissions = permissions;
    }

    /**
     * 返回当前身份可进入的工作区；平台身份返回平台工作区，租户身份仅返回自身启用的租户。
     *
     * @return 当前身份可用的工作区视图列表
     */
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

    /**
     * 校验平台租户查看权限，按标识升序查询租户。
     *
     * @return 租户名称、编码和启用状态列表
     */
    public List<Map<String, Object>> tenants() {
        require("platform.tenants.read");
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Tenant item : tenants.selectList(new QueryWrapper<Tenant>().orderByAsc("id"))) result.add(view(item));
        return result;
    }

    /**
     * 校验平台权限及租户编码唯一性，在事务中创建租户、初始化权限并创建租户管理员。
     *
     * @param code 新租户的唯一编码
     * @param name 租户显示名称
     * @param admin 新租户的管理员登录账号
     * @param password 符合密码策略的初始密码或重置密码
     * @return 新建租户视图
     */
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

    /**
     * 锁定租户后修改启用状态并记录审计；保留租户原有数据。
     *
     * @param id 租户标识
     * @param enabled 是否启用目标记录
     */
    @Transactional
    public void setTenantEnabled(long id, boolean enabled) {
        require("platform.tenants.write");
        Tenant tenant = tenants.selectOne(new QueryWrapper<Tenant>().eq("id", id).last("FOR UPDATE"));
        if (tenant == null) throw new IllegalArgumentException("租户不存在");
        tenant.enabled = enabled; tenants.updateById(tenant); audit(enabled ? "TENANT_ENABLE" : "TENANT_DISABLE", id, id);
    }

    /**
     * 校验平台租户管理员管理权限，查询指定租户的管理员账号。
     *
     * @param tenantId 目标租户标识
     * @return 租户管理员账号视图列表
     */
    public List<Map<String, Object>> tenantAdmins(long tenantId) {
        require("platform.tenants.admin");
        if (tenants.selectById(tenantId) == null) throw new IllegalArgumentException("租户不存在");
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (AdminUser item : users.selectList(new QueryWrapper<AdminUser>().eq("tenant_id", tenantId)
                .eq("role_name", "TENANT_ADMIN").orderByAsc("id"))) result.add(view(item));
        return result;
    }

    /**
     * 锁定可用租户并创建管理员账号，首次登录须修改密码。
     *
     * @param tenantId 目标租户标识
     * @param username 管理端登录账号
     * @param password 符合密码策略的初始密码或重置密码
     * @return 新建管理员的非敏感账号视图
     */
    @Transactional
    public Map<String, Object> createTenantAdmin(long tenantId, String username, String password) {
        require("platform.tenants.admin"); lockScope(tenantId);
        AdminUser user = createUser(tenantId, username, password, "TENANT_ADMIN");
        audit("TENANT_ADMIN_CREATE", tenantId, user.id); return view(user);
    }

    /**
     * 修改租户管理员启用状态，要求至少保留一个启用管理员；同步更新凭据版本并清除该账号会话。
     *
     * @param tenantId 目标租户标识
     * @param userId 管理端账号标识
     * @param enabled 是否启用目标记录
     */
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

    /**
     * 重置租户管理员密码、要求下次登录修改，并清除锁定状态及原有会话。
     *
     * @param tenantId 目标租户标识
     * @param userId 管理端账号标识
     * @param password 符合密码策略的初始密码或重置密码
     */
    @Transactional
    public void resetTenantAdminPassword(long tenantId, long userId, String password) {
        require("platform.tenants.admin"); lockScope(tenantId);
        AdminUser user = tenantAdmin(tenantId, userId); ConsoleAuthServiceImpl.validatePassword(password);
        user.passwordHash = encoder.encode(password); user.mustChangePassword = true; user.failedAttempts = 0;
        user.lockedUntil = null; user.credentialVersion = user.credentialVersion + 1; users.updateById(user);
        sessions.delete(new QueryWrapper<AdminSession>().eq("user_id", user.id));
        audit("TENANT_ADMIN_PASSWORD_RESET", tenantId, userId);
    }

    /**
     * 锁定并读取指定租户的管理员账号，校验账号所属租户和管理员类型。
     *
     * @param tenantId 目标租户标识
     * @param userId 管理端账号标识
     * @return 已校验归属的管理员实体
     */
    private AdminUser tenantAdmin(long tenantId, long userId) {
        AdminUser user = users.selectOne(new QueryWrapper<AdminUser>().eq("tenant_id", tenantId).eq("id", userId)
                .eq("role_name", "TENANT_ADMIN").last("FOR UPDATE"));
        if (user == null) throw new IllegalArgumentException("租户管理员不存在");
        return user;
    }

    /**
     * 校验当前权限范围的成员查看权限，列出当前工作区账号。
     *
     * @return 不包含密码的账号视图列表
     */
    public List<Map<String, Object>> members() {
        ConsoleIdentity actor = requireMemberAdmin("read");
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (AdminUser user : users.selectList(new QueryWrapper<AdminUser>()
                .eq("tenant_id", actor.workspaceTenantId()).orderByAsc("id"))) result.add(view(user));
        return result;
    }

    /**
     * 校验当前权限范围的成员维护权限，只允许创建该范围的普通成员账号。
     *
     * @param username 管理端登录账号
     * @param password 符合密码策略的初始密码或重置密码
     * @param role 可选账号类型；必须与当前范围的普通成员类型一致
     * @return 新建成员的非敏感账号视图
     */
    @Transactional
    public Map<String, Object> createMember(String username, String password, String role) {
        ConsoleIdentity actor = requireMemberAdmin("write");
        String selected = actor.subjectTenantId() == 0 ? "PLATFORM_MEMBER" : "TENANT_MEMBER";
        if (role != null && !selected.equals(role)) throw new ConsoleAccessDeniedException("只能创建本范围的普通成员");
        AdminUser user = createUser(actor.workspaceTenantId(), username, password, selected);
        audit("USER_CREATE", actor.workspaceTenantId(), user.id);
        return view(user);
    }

    /**
     * 锁定当前范围并修改普通成员启用状态，同时更新凭据版本、清除原会话并记录审计。
     *
     * @param id 普通成员账号标识
     * @param enabled 是否启用目标记录
     */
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

    /**
     * 重置当前范围普通成员的密码，要求下次登录修改，并清除锁定状态及原有会话。
     *
     * @param id 普通成员账号标识
     * @param password 符合密码策略的初始密码或重置密码
     */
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

    /**
     * 校验账号格式、密码要求及租户内账号唯一性，保存密码摘要并要求首次登录改密。
     *
     * @param tenantId 目标租户标识
     * @param username 管理端登录账号
     * @param password 符合密码策略的初始密码或重置密码
     * @param role 要创建的账号类型
     * @return 新建的管理端账号实体
     */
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
    /**
     * 锁定目标账号并校验它属于当前工作区且是当前权限范围的普通成员。
     *
     * @param actor 当前已认证的管理端操作人身份
     * @param id 待检查的账号标识
     * @return 可由当前操作人管理的普通成员账号
     */
    private AdminUser manageable(ConsoleIdentity actor, long id) {
        AdminUser user = users.selectOne(new QueryWrapper<AdminUser>().eq("id", id)
                .eq("tenant_id", actor.workspaceTenantId()).last("FOR UPDATE"));
        if (user == null) throw new IllegalArgumentException("账号不存在或无权访问");
        String ordinary = actor.subjectTenantId() == 0 ? "PLATFORM_MEMBER" : "TENANT_MEMBER";
        if (!ordinary.equals(user.roleName)) throw new ConsoleAccessDeniedException("只能管理本范围普通成员");
        return user;
    }
    /**
     * 对平台管理员行或启用的租户行加锁，用于序列化账号管理操作。
     *
     * @param tenantId 权限范围标识；0 表示平台
     */
    private void lockScope(long tenantId) {
        if (tenantId == 0) {
            users.selectOne(new QueryWrapper<AdminUser>().eq("tenant_id", 0).eq("role_name", "PLATFORM_ADMIN")
                    .orderByAsc("id").last("LIMIT 1 FOR UPDATE"));
        } else {
            Tenant tenant = tenants.selectOne(new QueryWrapper<Tenant>().eq("id", tenantId).last("FOR UPDATE"));
            if (tenant == null || !Boolean.TRUE.equals(tenant.enabled)) throw new ConsoleAccessDeniedException("租户不可用");
        }
    }
    /**
     * 根据当前身份所在平台或租户平面检查成员管理权限。
     *
     * @param action 成员管理权限动作，如 read 或 write
     * @return 已认证且具有相应权限的操作人身份
     */
    private ConsoleIdentity requireMemberAdmin(String action) {
        ConsoleIdentity actor = ConsoleContext.require();
        require((actor.subjectTenantId() == 0 ? "platform.members." : "tenant.members.") + action);
        return actor;
    }
    /**
     * 检查当前管理端身份是否具有指定有效权限，无权时拒绝操作。
     *
     * @param code 必须具备的权限编码
     */
    private void require(String code) {
        ConsoleIdentity actor = ConsoleContext.require();
        if (!permissions.effective(actor).contains(code)) throw new ConsoleAccessDeniedException("当前账号没有操作权限");
    }
    /**
     * 记录账号或租户管理操作的操作者、作用范围、目标和时间。
     *
     * @param action 权限动作或审计动作
     * @param tenantId 目标租户标识
     * @param targetId 审计目标对象标识
     */
    private void audit(String action, long tenantId, long targetId) {
        ConsoleIdentity actor = ConsoleContext.require(); SecurityAudit event = new SecurityAudit();
        event.operatorId = actor.userId(); event.subjectTenantId = actor.subjectTenantId();
        event.targetTenantId = tenantId; event.targetId = targetId; event.action = action;
        event.createdAt = LocalDateTime.now(); audits.insert(event);
    }
    /**
     * 将租户实体转换为标识、名称、编码和状态视图。
     *
     * @param item 租户实体
     * @return 租户展示字段
     */
    private Map<String, Object> view(Tenant item) {
        return Map.of("id", item.id, "name", item.name, "code", item.code, "enabled", item.enabled);
    }
    /**
     * 将管理端账号转换为非敏感视图，不返回密码摘要。
     *
     * @param item 管理端账号实体
     * @return 账号标识、名称、角色、状态及创建时间
     */
    private Map<String, Object> view(AdminUser item) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("id", item.id); result.put("username", item.username); result.put("role", item.roleName);
        result.put("enabled", item.enabled); result.put("mustChangePassword", item.mustChangePassword);
        result.put("createdAt", item.createdAt); return result;
    }
}
