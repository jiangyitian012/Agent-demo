package com.aic4j.service.impl;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.security.PermissionRegistry;
import com.aic4j.security.TenantContext;
import com.aic4j.service.ConsoleAccessDeniedException;
import com.aic4j.service.PermissionService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import jakarta.annotation.PostConstruct;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/** 角色授权与租户能力取交集；每次请求读取最新状态。 */
@Service
public class PermissionServiceImpl implements PermissionService {
    private static final String DEFAULT_ROLE = "member-default";
    private final PermissionDefinitionMapper definitions;
    private final PermissionRoleMapper roles;
    private final RolePermissionMapper rolePermissions;
    private final UserRoleMapper userRoles;
    private final TenantPermissionGrantMapper grants;
    private final RbacInitializationMapper initialized;
    private final SkillPermissionInitializationMapper skillInitialized;
    private final TenantMapper tenants;
    private final AdminUserMapper users;
    private final SecurityAuditMapper audits;
    private final TransactionTemplate transactions;

    public PermissionServiceImpl(PermissionDefinitionMapper definitions, PermissionRoleMapper roles,
            RolePermissionMapper rolePermissions, UserRoleMapper userRoles, TenantPermissionGrantMapper grants,
            RbacInitializationMapper initialized, SkillPermissionInitializationMapper skillInitialized, TenantMapper tenants, AdminUserMapper users,
            SecurityAuditMapper audits, TransactionTemplate transactions) {
        this.definitions = definitions; this.roles = roles; this.rolePermissions = rolePermissions;
        this.userRoles = userRoles; this.grants = grants; this.initialized = initialized; this.skillInitialized = skillInitialized;
        this.tenants = tenants; this.users = users; this.audits = audits; this.transactions = transactions;
    }

    /** 幂等补齐系统权限，已有租户只初始化一次，重启不会恢复被撤销的授权。 */
    @PostConstruct
    public void initialize() {
        int order = 0;
        for (PermissionRegistry.Item item : PermissionRegistry.items()) {
            if (definitions.selectById(item.code()) != null) continue;
            PermissionDefinition row = new PermissionDefinition(); row.code = item.code(); row.label = item.label();
            row.plane = item.plane(); row.kind = item.kind(); row.groupName = item.group(); row.enabled = true; row.sortOrder = order++;
            try { definitions.insert(row); } catch (DuplicateKeyException concurrent) { /* 另一实例已注册。 */ }
        }
        for (Tenant tenant : tenants.selectList(null)) { initializeTenant(tenant.id); initializeSkillPermissions(tenant.id); }
    }

    public void initializeTenant(final long tenantId) {
        final Long previous = TenantContext.optional();
        try {
            transactions.execute(new TransactionCallback<Void>() {
                public Void doInTransaction(org.springframework.transaction.TransactionStatus status) {
                    Tenant locked = tenants.selectOne(new QueryWrapper<Tenant>().eq("id", tenantId).last("FOR UPDATE"));
                    if (locked == null) throw new IllegalArgumentException("租户不存在");
                    if (initialized.selectById(tenantId) != null) return null;
                    TenantContext.set(tenantId);
                    for (PermissionRegistry.Item item : PermissionRegistry.items()) {
                        if (!"TENANT".equals(item.plane())) continue;
                        TenantPermissionGrant grant = new TenantPermissionGrant(); grant.tenantId = tenantId;
                        grant.permissionCode = item.code(); grants.insert(grant);
                    }
                    PermissionRole member = new PermissionRole(); member.tenantId = tenantId; member.code = DEFAULT_ROLE;
                    member.name = "默认成员"; member.description = "原有成员的查看和调试权限";
                    member.builtin = true; member.enabled = true; member.createdAt = LocalDateTime.now(); roles.insert(member);
                    for (String code : defaultMemberPermissions()) addRolePermission(tenantId, member.id, code);
                    for (AdminUser user : users.selectList(new QueryWrapper<AdminUser>().eq("tenant_id", tenantId).eq("role_name", "TENANT_MEMBER")))
                        addUserRole(tenantId, user.id, member.id);
                    RbacInitialization marker = new RbacInitialization(); marker.id = tenantId;
                    marker.completedAt = LocalDateTime.now(); initialized.insert(marker);
                    SkillPermissionInitialization skillMarker = new SkillPermissionInitialization();
                    skillMarker.id = tenantId; skillMarker.completedAt = LocalDateTime.now(); skillInitialized.insert(skillMarker);
                    return null;
                }
            });
        } finally { restore(previous); }
    }

    /** 旧租户仅按原智能体和图权限上限补齐一次技能能力，不修改成员角色。 */
    private void initializeSkillPermissions(final long tenantId) {
        final Long previous = TenantContext.optional();
        try {
            transactions.execute(new TransactionCallback<Void>() {
                public Void doInTransaction(org.springframework.transaction.TransactionStatus status) {
                    Tenant locked = tenants.selectOne(new QueryWrapper<Tenant>().eq("id", tenantId).last("FOR UPDATE"));
                    if (locked == null || skillInitialized.selectById(tenantId) != null) return null;
                    TenantContext.set(tenantId);
                    if (hasTenantGrant("menu.tenant.agents")) addSkillGrant(tenantId, "menu.tenant.skills");
                    if (hasTenantGrant("tenant.agents.read")) addSkillGrant(tenantId, "tenant.skills.read");
                    if (hasTenantGrant("tenant.agents.write")) {
                        addSkillGrant(tenantId, "tenant.skills.write"); addSkillGrant(tenantId, "tenant.skills.publish");
                    }
                    if (hasTenantGrant("tenant.graph.run")) addSkillGrant(tenantId, "tenant.skills.run");
                    SkillPermissionInitialization marker = new SkillPermissionInitialization();
                    marker.id = tenantId; marker.completedAt = LocalDateTime.now(); skillInitialized.insert(marker); return null;
                }
            });
        } finally { restore(previous); }
    }

    private boolean hasTenantGrant(String code) {
        return grants.selectCount(new QueryWrapper<TenantPermissionGrant>().eq("permission_code", code)) > 0;
    }

    private void addSkillGrant(long tenantId, String code) {
        if (hasTenantGrant(code)) return;
        TenantPermissionGrant grant = new TenantPermissionGrant(); grant.tenantId = tenantId; grant.permissionCode = code; grants.insert(grant);
    }

    public Set<String> effective(ConsoleIdentity identity) {
        Long previous = TenantContext.optional();
        try {
            long tenantId = identity.subjectTenantId(); TenantContext.set(tenantId);
            String plane = tenantId == 0 ? "PLATFORM" : "TENANT";
            Set<String> allowed = enabledCodes(plane);
            if (tenantId != 0) {
                Set<String> scope = new LinkedHashSet<String>();
                for (TenantPermissionGrant item : grants.selectList(null)) scope.add(item.permissionCode);
                allowed.retainAll(scope);
            }
            if ("PLATFORM_ADMIN".equals(identity.role()) && tenantId == 0) return allowed;
            if ("TENANT_ADMIN".equals(identity.role()) && tenantId != 0) return allowed;
            Set<String> assigned = new LinkedHashSet<String>();
            for (UserRole relation : userRoles.selectList(new QueryWrapper<UserRole>().eq("user_id", identity.userId()))) {
                PermissionRole role = roles.selectById(relation.roleId);
                if (role == null || !Boolean.TRUE.equals(role.enabled)) continue;
                for (RolePermission item : rolePermissions.selectList(new QueryWrapper<RolePermission>().eq("role_id", role.id)))
                    assigned.add(item.permissionCode);
            }
            assigned.retainAll(allowed); return assigned;
        } finally { restore(previous); }
    }

    public List<Map<String, Object>> catalog(String requestedPlane) {
        ConsoleIdentity actor = ConsoleContext.require();
        require(actor, actor.subjectTenantId() == 0 ? "platform.roles.read" : "tenant.roles.read");
        String plane = actor.subjectTenantId() == 0 ? "PLATFORM" : "TENANT";
        if (requestedPlane != null && !requestedPlane.isBlank() && !plane.equals(requestedPlane))
            throw new ConsoleAccessDeniedException("无权查看其他权限平面");
        Set<String> possible = effective(actor);
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (PermissionDefinition item : definitions.selectList(new QueryWrapper<PermissionDefinition>()
                .eq("plane", plane).eq("enabled", true).orderByAsc("sort_order").orderByAsc("code")))
            if (possible.contains(item.code) && valid(item)) result.add(view(item));
        return result;
    }

    public List<Map<String, Object>> roles() {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, roleCode(actor, "read"));
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (PermissionRole item : roles.selectList(new QueryWrapper<PermissionRole>().orderByAsc("id"))) result.add(view(item));
        return result;
    }

    @Transactional
    public Map<String, Object> createRole(RoleInput input) {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, roleCode(actor, "write"));
        PermissionRole item = new PermissionRole(); item.tenantId = actor.subjectTenantId();
        item.code = "role_" + UUID.randomUUID().toString().replace("-", "");
        apply(item, input); item.builtin = false; item.enabled = true; item.createdAt = LocalDateTime.now();
        roles.insert(item); audit(actor, "ROLE_CREATE", actor.subjectTenantId(), item.id); return view(item);
    }

    @Transactional
    public Map<String, Object> updateRole(long roleId, RoleInput input) {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, roleCode(actor, "write"));
        PermissionRole item = role(roleId); if (Boolean.TRUE.equals(item.builtin)) throw new IllegalArgumentException("内置角色不能修改");
        apply(item, input); roles.updateById(item); audit(actor, "ROLE_UPDATE", actor.subjectTenantId(), item.id); return view(item);
    }

    @Transactional
    public void deleteRole(long roleId) {
        ConsoleIdentity actor = ConsoleContext.require(); lockScope(actor.subjectTenantId()); require(actor, roleCode(actor, "write"));
        PermissionRole item = role(roleId); if (Boolean.TRUE.equals(item.builtin)) throw new IllegalArgumentException("内置角色不能删除");
        if (userRoles.selectCount(new QueryWrapper<UserRole>().eq("role_id", roleId)) > 0)
            throw new IllegalArgumentException("角色仍有成员，请先解除分配");
        rolePermissions.delete(new QueryWrapper<RolePermission>().eq("role_id", roleId)); roles.deleteById(roleId);
        audit(actor, "ROLE_DELETE", actor.subjectTenantId(), roleId);
    }

    public Map<String, Object> rolePermissions(long roleId) {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, roleCode(actor, "read")); role(roleId);
        return Map.of("codes", codesForRole(roleId));
    }

    @Transactional
    public void setRolePermissions(long roleId, List<String> codes) {
        ConsoleIdentity actor = ConsoleContext.require(); lockScope(actor.subjectTenantId()); require(actor, roleCode(actor, "write"));
        PermissionRole item = role(roleId); if (Boolean.TRUE.equals(item.builtin)) throw new IllegalArgumentException("内置角色不能修改");
        Set<String> requested = normalize(codes); Set<String> possible = effective(actor);
        if (!possible.containsAll(requested)) throw new ConsoleAccessDeniedException("不能授予本人或本租户未获授权的权限");
        checkDependencies(requested);
        rolePermissions.delete(new QueryWrapper<RolePermission>().eq("role_id", roleId));
        for (String code : requested) addRolePermission(actor.subjectTenantId(), roleId, code);
        audit(actor, "ROLE_GRANTS", actor.subjectTenantId(), roleId);
    }

    public List<Long> userRoles(long userId) {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, memberCode(actor, "read"));
        member(actor, userId); List<Long> result = new ArrayList<Long>();
        for (UserRole relation : userRoles.selectList(new QueryWrapper<UserRole>().eq("user_id", userId))) result.add(relation.roleId);
        return result;
    }

    @Transactional
    public void setUserRoles(long userId, List<Long> roleIds) {
        ConsoleIdentity actor = ConsoleContext.require(); lockScope(actor.subjectTenantId()); require(actor, memberCode(actor, "write"));
        AdminUser user = member(actor, userId);
        if (!List.of("TENANT_MEMBER", "PLATFORM_MEMBER").contains(user.roleName))
            throw new ConsoleAccessDeniedException("不能通过角色分配修改管理员身份");
        if (roleIds == null || roleIds.size() > 50) throw new IllegalArgumentException("角色列表无效");
        Set<Long> unique = new LinkedHashSet<Long>(roleIds);
        if (unique.contains(null) || unique.size() != roleIds.size()) throw new IllegalArgumentException("角色列表无效或重复");
        Set<String> possible = effective(actor);
        for (Long id : unique) {
            PermissionRole role = role(id);
            if (!Boolean.TRUE.equals(role.enabled) || !possible.containsAll(codesForRole(id)))
                throw new ConsoleAccessDeniedException("不能分配未授权、已停用或其他租户的角色");
        }
        userRoles.delete(new QueryWrapper<UserRole>().eq("user_id", userId));
        for (Long id : unique) addUserRole(actor.subjectTenantId(), userId, id);
        audit(actor, "USER_ROLES", actor.subjectTenantId(), userId);
    }

    public void assignDefaultRole(long tenantId, long userId) {
        Long previous = TenantContext.optional();
        try {
            TenantContext.set(tenantId);
            PermissionRole role = roles.selectOne(new QueryWrapper<PermissionRole>().eq("code", DEFAULT_ROLE));
            if (role == null) throw new IllegalStateException("租户默认角色尚未初始化");
            addUserRole(tenantId, userId, role.id);
        } finally { restore(previous); }
    }

    public Map<String, Object> tenantGrants(long tenantId) {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, "platform.tenants.grant"); requireTenant(tenantId);
        Long previous = TenantContext.optional();
        try {
            TenantContext.set(tenantId); List<String> selected = new ArrayList<String>();
            for (TenantPermissionGrant item : grants.selectList(null)) selected.add(item.permissionCode);
            return Map.of("codes", selected, "catalog", tenantCatalog());
        } finally { restore(previous); }
    }

    @Transactional
    public void setTenantGrants(long tenantId, List<String> codes) {
        ConsoleIdentity actor = ConsoleContext.require(); lockScope(tenantId); require(actor, "platform.tenants.grant"); requireTenant(tenantId);
        Set<String> requested = normalize(codes); Set<String> available = enabledCodes("TENANT");
        if (!available.containsAll(requested)) throw new IllegalArgumentException("只能授权已启用的租户权限");
        if (!requested.containsAll(PermissionRegistry.requiredTenantAdministration()))
            throw new IllegalArgumentException("租户成员和角色管理的基础权限必须保留");
        checkDependencies(requested);
        Long previous = TenantContext.optional();
        try {
            TenantContext.set(tenantId); grants.delete(new QueryWrapper<TenantPermissionGrant>());
            for (String code : requested) { TenantPermissionGrant item = new TenantPermissionGrant(); item.tenantId = tenantId; item.permissionCode = code; grants.insert(item); }
            audit(actor, "TENANT_GRANTS", tenantId, tenantId);
        } finally { restore(previous); }
    }

    public List<Map<String, Object>> platformCatalog() {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, "platform.permissions.read");
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (PermissionDefinition item : definitions.selectList(new QueryWrapper<PermissionDefinition>().orderByAsc("plane").orderByAsc("sort_order").orderByAsc("code")))
            if (valid(item)) result.add(view(item));
        return result;
    }

    @Transactional
    public void updateDefinition(String code, String label, boolean enabled) {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, "platform.permissions.write");
        PermissionDefinition item = definitions.selectById(code);
        if (item == null || !valid(item)) throw new IllegalArgumentException("权限不存在");
        if (label == null || label.isBlank() || label.trim().length() > 120) throw new IllegalArgumentException("权限名称无效");
        if (!enabled && (PermissionRegistry.requiredTenantAdministration().contains(code)
                || Set.of("platform.permissions.read", "platform.permissions.write", "menu.platform.permissions").contains(code)))
            throw new IllegalArgumentException("基础管理权限不能停用");
        item.label = label.trim(); item.enabled = enabled; definitions.updateById(item);
        audit(actor, "PERMISSION_UPDATE", 0, null);
    }

    private List<Map<String, Object>> tenantCatalog() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (PermissionDefinition item : definitions.selectList(new QueryWrapper<PermissionDefinition>()
                .eq("plane", "TENANT").eq("enabled", true).orderByAsc("sort_order").orderByAsc("code")))
            if (valid(item)) result.add(view(item));
        return result;
    }
    private Set<String> enabledCodes(String plane) {
        Set<String> result = new LinkedHashSet<String>();
        for (PermissionDefinition item : definitions.selectList(new QueryWrapper<PermissionDefinition>().eq("plane", plane).eq("enabled", true)))
            if (valid(item)) result.add(item.code);
        return result;
    }
    private boolean valid(PermissionDefinition item) {
        PermissionRegistry.Item registered = PermissionRegistry.find(item.code);
        return registered != null && registered.plane().equals(item.plane) && registered.kind().equals(item.kind);
    }
    private Set<String> codesForRole(long roleId) {
        Set<String> result = new LinkedHashSet<String>();
        for (RolePermission item : rolePermissions.selectList(new QueryWrapper<RolePermission>().eq("role_id", roleId))) result.add(item.permissionCode);
        return result;
    }
    private void addRolePermission(long tenantId, long roleId, String code) {
        RolePermission item = new RolePermission(); item.tenantId = tenantId; item.roleId = roleId; item.permissionCode = code; rolePermissions.insert(item);
    }
    private void addUserRole(long tenantId, long userId, long roleId) {
        UserRole item = new UserRole(); item.tenantId = tenantId; item.userId = userId; item.roleId = roleId; userRoles.insert(item);
    }
    private Set<String> defaultMemberPermissions() {
        return Set.of("menu.tenant.graph", "menu.tenant.agents", "menu.tenant.prompts", "menu.tenant.knowledge",
                "menu.tenant.memory", "menu.tenant.docs", "tenant.graph.run", "tenant.agents.read", "tenant.models.read",
                "tenant.prompts.read", "tenant.knowledge.read", "tenant.knowledge.recall", "tenant.memory.read");
    }
    private void checkDependencies(Set<String> codes) {
        for (String code : codes) {
            if (code.endsWith(".write")) {
                String read = code.substring(0, code.length() - 6) + ".read";
                if (PermissionRegistry.find(read) != null && !codes.contains(read)) throw new IllegalArgumentException("维护权限需要同时授予对应查看权限：" + read);
            }
        }
        if (codes.contains("tenant.knowledge.recall") && !codes.contains("tenant.knowledge.read"))
            throw new IllegalArgumentException("知识召回需要知识查看权限");
        if (codes.contains("tenant.graph.run") && (!codes.contains("tenant.agents.read")
                || !codes.contains("tenant.knowledge.read") || !codes.contains("tenant.memory.read")))
            throw new IllegalArgumentException("图调试需要智能体、知识库和记忆库查看权限");
        if ((codes.contains("platform.tenants.admin") || codes.contains("platform.tenants.grant"))
                && !codes.contains("platform.tenants.read")) throw new IllegalArgumentException("租户管理操作需要租户查看权限");
    }
    private Set<String> normalize(List<String> codes) {
        if (codes == null || codes.size() > 200) throw new IllegalArgumentException("权限列表无效");
        Set<String> result = new LinkedHashSet<String>();
        for (String code : codes) {
            if (code == null || PermissionRegistry.find(code) == null || !result.add(code))
                throw new IllegalArgumentException("权限编码无效或重复");
        }
        return result;
    }
    private PermissionRole role(long id) {
        PermissionRole item = roles.selectById(id);
        if (item == null) throw new IllegalArgumentException("角色不存在或无权访问"); return item;
    }
    private AdminUser member(ConsoleIdentity actor, long id) {
        AdminUser item = users.selectOne(new QueryWrapper<AdminUser>().eq("id", id).eq("tenant_id", actor.subjectTenantId()));
        if (item == null) throw new IllegalArgumentException("成员不存在或无权访问"); return item;
    }
    private void requireTenant(long id) { if (tenants.selectById(id) == null) throw new IllegalArgumentException("租户不存在"); }
    /** 同一租户的授权调整串行化，防止并发分配角色时绕过授权上限。 */
    private void lockScope(long tenantId) {
        if (tenantId == 0) {
            AdminUser root = users.selectOne(new QueryWrapper<AdminUser>().eq("tenant_id", 0)
                    .eq("role_name", "PLATFORM_ADMIN").orderByAsc("id").last("LIMIT 1 FOR UPDATE"));
            if (root == null) throw new IllegalStateException("平台管理员不存在");
        } else if (tenants.selectOne(new QueryWrapper<Tenant>().eq("id", tenantId).last("FOR UPDATE")) == null)
            throw new IllegalArgumentException("租户不存在");
    }
    private void require(ConsoleIdentity actor, String code) {
        if (!effective(actor).contains(code)) throw new ConsoleAccessDeniedException("当前账号没有操作权限");
    }
    private String roleCode(ConsoleIdentity actor, String action) { return (actor.subjectTenantId() == 0 ? "platform.roles." : "tenant.roles.") + action; }
    private String memberCode(ConsoleIdentity actor, String action) { return (actor.subjectTenantId() == 0 ? "platform.members." : "tenant.members.") + action; }
    private void apply(PermissionRole item, RoleInput input) {
        if (input == null || input.name() == null || input.name().isBlank() || input.name().trim().length() > 120)
            throw new IllegalArgumentException("角色名称无效");
        if (input.description() != null && input.description().length() > 500) throw new IllegalArgumentException("角色描述过长");
        item.name = input.name().trim(); item.description = input.description() == null ? "" : input.description().trim();
    }
    private void audit(ConsoleIdentity actor, String action, long tenantId, Long targetId) {
        SecurityAudit event = new SecurityAudit(); event.operatorId = actor.userId(); event.subjectTenantId = actor.subjectTenantId();
        event.targetTenantId = tenantId; event.action = action; event.targetId = targetId; event.createdAt = LocalDateTime.now(); audits.insert(event);
    }
    private Map<String, Object> view(PermissionDefinition item) {
        return Map.of("code", item.code, "label", item.label, "plane", item.plane, "kind", item.kind,
                "group", item.groupName, "enabled", item.enabled);
    }
    private Map<String, Object> view(PermissionRole item) {
        Map<String, Object> result = new LinkedHashMap<String, Object>(); result.put("id", item.id); result.put("code", item.code);
        result.put("name", item.name); result.put("description", item.description); result.put("builtin", item.builtin);
        result.put("enabled", item.enabled); result.put("createdAt", item.createdAt); return result;
    }
    private void restore(Long previous) { if (previous == null) TenantContext.clear(); else TenantContext.set(previous); }
}
