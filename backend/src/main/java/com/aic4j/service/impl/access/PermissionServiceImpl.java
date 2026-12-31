package com.aic4j.service.impl.access;

import com.aic4j.config.DatabaseStartup;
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

/**
 * 平台和租户的角色权限服务：维护权限目录、租户授权上限、角色与成员分配。
 * 计算成员权限时先取启用权限及租户授权范围，再与成员启用角色的权限取交集。
 */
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
    private final ToolPermissionInitMapper toolInitialized;
    private final TenantMapper tenants;
    private final AdminUserMapper users;
    private final SecurityAuditMapper audits;
    private final TransactionTemplate transactions;
    private final DatabaseStartup startup;

    /**
     * 注入权限目录、角色、成员、租户授权和审计数据访问接口。
     *
     * @param definitions 系统权限目录访问接口
     * @param roles 角色定义访问接口
     * @param rolePermissions 角色与权限关系访问接口
     * @param userRoles 用户与角色关系访问接口
     * @param grants 平台授予租户的权限上限访问接口
     * @param initialized 租户权限初始化标记访问接口
     * @param toolInitialized 工具权限一次性初始化标记，避免重启恢复已撤销的授权
     * @param skillInitialized 租户技能权限初始化标记访问接口
     * @param tenants 租户基本信息访问接口
     * @param users 管理端账号访问接口
     * @param audits 权限变更审计访问接口
     * @param transactions 用于初始化和授权变更的事务模板
     * @param startup 生产环境只读权限目录，不补授权或锁定租户
     */
    public PermissionServiceImpl(PermissionDefinitionMapper definitions, PermissionRoleMapper roles,
            RolePermissionMapper rolePermissions, UserRoleMapper userRoles, TenantPermissionGrantMapper grants,
            RbacInitializationMapper initialized, SkillPermissionInitializationMapper skillInitialized,
            ToolPermissionInitMapper toolInitialized, TenantMapper tenants, AdminUserMapper users,
            SecurityAuditMapper audits, TransactionTemplate transactions, DatabaseStartup startup) {
        this.startup = startup;
        this.definitions = definitions; this.roles = roles; this.rolePermissions = rolePermissions;
        this.userRoles = userRoles; this.grants = grants; this.initialized = initialized; this.skillInitialized = skillInitialized;
        this.toolInitialized = toolInitialized;
        this.tenants = tenants; this.users = users; this.audits = audits; this.transactions = transactions;
    }

    /**
     * 一次读取系统权限编码。生产环境只检查目录完整性，迁移和开发时补齐默认授权和角色。
     * 初始化标记防止服务重启时重新授予管理员已经撤销的权限。
     */
    @PostConstruct
    public void initialize() {
        Set<String> registered = new LinkedHashSet<>();
        for (PermissionDefinition row : definitions.selectList(new QueryWrapper<PermissionDefinition>().select("code"))) {
            registered.add(row.code);
        }
        List<PermissionRegistry.Item> items = PermissionRegistry.items();
        for (int order = 0; order < items.size(); order++) {
            PermissionRegistry.Item item = items.get(order);
            if (registered.contains(item.code())) continue;
            if (startup.validationOnly()) {
                throw new IllegalStateException("缺少权限定义 " + item.code() + "，请先单独执行 --migrate");
            }
            PermissionDefinition row = new PermissionDefinition();
            row.code = item.code();
            row.label = item.label();
            row.plane = item.plane();
            row.kind = item.kind();
            row.groupName = item.group();
            row.enabled = true;
            row.sortOrder = order;
            try {
                definitions.insert(row);
            } catch (DuplicateKeyException concurrent) {
                // 另一实例已注册同一编码，保留其已有启用状态。
            }
        }
        // 正常运行时新建租户仍由创建事务显式初始化，此处不再逐租户加锁。
        if (startup.validationOnly()) return;
        for (Tenant tenant : tenants.selectList(null)) {
            initializeTenant(tenant.id);
            initializeExtensionPermissions(tenant.id);
        }
    }

    /**
     * 在事务中初始化租户能力、默认成员角色及历史成员的角色分配。
     * 先锁定租户并检查初始化标记，已经初始化的租户直接跳过。
     *
     * @param tenantId 待初始化的租户标识
     */
    public void initializeTenant(final long tenantId) {
        final Long previous = TenantContext.optional();
        try {
            transactions.execute(new TransactionCallback<Void>()
            {
                /**
                 * 锁定目标租户，创建默认授权及角色，并写入已初始化标记。
                 *
                 * @param status 当前数据库事务状态
                 * @return 无业务返回值，固定为 null
                 */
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
                    markToolPermissions(tenantId);
                    return null;
                }
            });
        } finally { restore(previous); }
    }

    /**
     * 为旧租户一次性补充技能和工具权限上限，依据已有智能体菜单、读写和图执行授权决定补充内容。
     * 该初始化不修改成员角色；两种权限分别记录初始化标记，跳过已有标记的部分。
     *
     * @param tenantId 要处理的租户标识
     */
    private void initializeExtensionPermissions(final long tenantId) {
        final Long previous = TenantContext.optional();
        try {
            transactions.execute(new TransactionCallback<Void>()
            {
                /**
                 * 锁定目标租户，按既有能力补齐技能授权上限并写入初始化标记。
                 *
                 * @param status 当前数据库事务状态
                 * @return 无业务返回值，固定为 null
                 */
                public Void doInTransaction(org.springframework.transaction.TransactionStatus status) {
                    Tenant locked = tenants.selectOne(new QueryWrapper<Tenant>().eq("id", tenantId).last("FOR UPDATE"));
                    if (locked == null) return null;
                    TenantContext.set(tenantId);
                    if (toolInitialized.selectById(tenantId) == null) {
                        if (hasTenantGrant("menu.tenant.agents")) addTenantGrant(tenantId, "menu.tenant.tools");
                        if (hasTenantGrant("tenant.agents.read")) addTenantGrant(tenantId, "tenant.tools.read");
                        if (hasTenantGrant("tenant.agents.write")) {
                            addTenantGrant(tenantId, "tenant.tools.write");
                            addTenantGrant(tenantId, "tenant.tools.bind");
                        }
                        if (hasTenantGrant("tenant.graph.run")) addTenantGrant(tenantId, "tenant.tools.use");
                        if (hasTenantGrant("tenant.access.write") && hasTenantGrant("tenant.agents.read"))
                            addTenantGrant(tenantId, "tenant.tools.grant");
                        markToolPermissions(tenantId);
                    }
                    if (skillInitialized.selectById(tenantId) != null) return null;
                    if (hasTenantGrant("menu.tenant.agents")) addTenantGrant(tenantId, "menu.tenant.skills");
                    if (hasTenantGrant("tenant.agents.read")) addTenantGrant(tenantId, "tenant.skills.read");
                    if (hasTenantGrant("tenant.agents.write")) {
                        addTenantGrant(tenantId, "tenant.skills.write"); addTenantGrant(tenantId, "tenant.skills.publish");
                    }
                    if (hasTenantGrant("tenant.graph.run")) addTenantGrant(tenantId, "tenant.skills.run");
                    SkillPermissionInitialization marker = new SkillPermissionInitialization();
                    marker.id = tenantId; marker.completedAt = LocalDateTime.now(); skillInitialized.insert(marker); return null;
                }
            });
        } finally { restore(previous); }
    }

    /** 与租户授权变更处于同一事务。以后即使撤销权限，重启也不会补回。 */
    private void markToolPermissions(long tenantId) {
        ToolPermissionInit marker = new ToolPermissionInit();
        marker.id = tenantId;
        marker.completedAt = LocalDateTime.now();
        toolInitialized.insert(marker);
    }

    /** 验证第三方调用是否仍在平台授予当前租户的能力范围内。 */
    public boolean tenantAllows(String code) {
        PermissionDefinition row = definitions.selectById(code);
        return TenantContext.require() > 0 && row != null && "TENANT".equals(row.plane)
                && Boolean.TRUE.equals(row.enabled) && hasTenantGrant(code);
    }

    /**
     * 检查当前租户是否已获得指定权限编码。
     *
     * @param code 权限编码
     * @return 当前租户存在该授权时为 true
     */
    private boolean hasTenantGrant(String code) {
        return grants.selectCount(new QueryWrapper<TenantPermissionGrant>().eq("permission_code", code)) > 0;
    }

    /**
     * 为租户补充一条尚不存在的技能权限上限。
     *
     * @param tenantId 目标租户标识
     * @param code 要补充的技能权限编码
     */
    private void addTenantGrant(long tenantId, String code) {
        if (hasTenantGrant(code)) return;
        TenantPermissionGrant grant = new TenantPermissionGrant(); grant.tenantId = tenantId; grant.permissionCode = code; grants.insert(grant);
    }

    /**
     * 计算管理端身份在其所属权限平面上的当前有效权限。
     * 租户权限先与平台授予该租户的能力取交集；普通成员再与其启用角色分配的权限取交集。
     * 平台管理员和租户管理员分别使用其所在平面的允许范围。
     *
     * @param identity 已认证的管理端用户及其所属租户、角色信息
     * @return 当前有效权限编码集合
     */
    public Set<String> effective(ConsoleIdentity identity) {
        Long previous = TenantContext.optional();
        try {
            long tenantId = identity.subjectTenantId(); TenantContext.set(tenantId);
            String plane = tenantId == 0 ? "PLATFORM" : "TENANT";
            // 从权限目录中筛选当前平面启用的编码；租户再受平台授权上限约束。
            Set<String> allowed = enabledCodes(plane);
            if (tenantId != 0) {
                Set<String> scope = new LinkedHashSet<String>();
                for (TenantPermissionGrant item : grants.selectList(null)) scope.add(item.permissionCode);
                allowed.retainAll(scope);
            }
            if ("PLATFORM_ADMIN".equals(identity.role()) && tenantId == 0) return allowed;
            if ("TENANT_ADMIN".equals(identity.role()) && tenantId != 0) return allowed;
            // 普通成员仅汇总启用角色的权限，最后与当前平面及租户能力范围取交集。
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

    /**
     * 查询当前身份所在权限平面的可见目录；只返回当前有效、启用且在系统注册的权限。
     *
     * @param requestedPlane 可选的 PLATFORM 或 TENANT 权限平面；必须与当前身份所在平面一致
     * @return 当前身份可见的权限定义视图列表
     */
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

    /**
     * 校验角色查看权限后，查询当前权限范围内的角色。
     *
     * @return 按标识升序排列的角色视图
     */
    public List<Map<String, Object>> roles() {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, roleCode(actor, "read"));
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (PermissionRole item : roles.selectList(new QueryWrapper<PermissionRole>().orderByAsc("id"))) result.add(view(item));
        return result;
    }

    /**
     * 校验角色维护权限，创建自定义角色并记录安全审计。
     *
     * @param input 角色名称和描述
     * @return 新建角色视图
     */
    @Transactional
    public Map<String, Object> createRole(RoleInput input) {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, roleCode(actor, "write"));
        PermissionRole item = new PermissionRole(); item.tenantId = actor.subjectTenantId();
        item.code = "role_" + UUID.randomUUID().toString().replace("-", "");
        apply(item, input); item.builtin = false; item.enabled = true; item.createdAt = LocalDateTime.now();
        roles.insert(item); audit(actor, "ROLE_CREATE", actor.subjectTenantId(), item.id); return view(item);
    }

    /**
     * 校验角色维护权限并更新自定义角色名称和描述；内置角色不能修改。
     *
     * @param roleId 当前权限范围内的角色标识
     * @param input 角色名称和描述
     * @return 更新后的角色视图
     */
    @Transactional
    public Map<String, Object> updateRole(long roleId, RoleInput input) {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, roleCode(actor, "write"));
        PermissionRole item = role(roleId); if (Boolean.TRUE.equals(item.builtin)) throw new IllegalArgumentException("内置角色不能修改");
        apply(item, input); roles.updateById(item); audit(actor, "ROLE_UPDATE", actor.subjectTenantId(), item.id); return view(item);
    }

    /**
     * 在权限范围锁内删除自定义角色及其权限；仍分配给成员的角色和内置角色不能删除。
     *
     * @param roleId 当前权限范围内的角色标识
     */
    @Transactional
    public void deleteRole(long roleId) {
        ConsoleIdentity actor = ConsoleContext.require(); lockScope(actor.subjectTenantId()); require(actor, roleCode(actor, "write"));
        PermissionRole item = role(roleId); if (Boolean.TRUE.equals(item.builtin)) throw new IllegalArgumentException("内置角色不能删除");
        if (userRoles.selectCount(new QueryWrapper<UserRole>().eq("role_id", roleId)) > 0)
            throw new IllegalArgumentException("角色仍有成员，请先解除分配");
        rolePermissions.delete(new QueryWrapper<RolePermission>().eq("role_id", roleId)); roles.deleteById(roleId);
        audit(actor, "ROLE_DELETE", actor.subjectTenantId(), roleId);
    }

    /**
     * 校验角色查看权限与角色归属后，查询该角色的权限编码。
     *
     * @param roleId 当前权限范围内的角色标识
     * @return 包含 codes 列表的结果
     */
    public Map<String, Object> rolePermissions(long roleId) {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, roleCode(actor, "read")); role(roleId);
        return Map.of("codes", codesForRole(roleId));
    }

    /**
     * 在权限范围锁内替换自定义角色的权限；授予范围不能超过操作人的有效权限，并须满足权限依赖。
     *
     * @param roleId 当前权限范围内的角色标识
     * @param codes 要授予或校验的权限编码集合
     */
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

    /**
     * 校验成员查看权限和成员归属后，查询其角色标识。
     *
     * @param userId 管理端成员账号标识
     * @return 成员已分配的角色标识列表
     */
    public List<Long> userRoles(long userId) {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, memberCode(actor, "read"));
        member(actor, userId); List<Long> result = new ArrayList<Long>();
        for (UserRole relation : userRoles.selectList(new QueryWrapper<UserRole>().eq("user_id", userId))) result.add(relation.roleId);
        return result;
    }

    /**
     * 在权限范围锁内替换普通成员的角色；拒绝管理员身份、重复或停用角色以及超出操作人授权的角色。
     *
     * @param userId 管理端成员账号标识
     * @param roleIds 要分配给成员的角色标识列表
     */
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

    /**
     * 在指定租户上下文中，为新成员分配已初始化的默认角色，结束后恢复原上下文。
     *
     * @param tenantId 目标租户标识
     * @param userId 管理端成员账号标识
     */
    public void assignDefaultRole(long tenantId, long userId) {
        Long previous = TenantContext.optional();
        try {
            TenantContext.set(tenantId);
            PermissionRole role = roles.selectOne(new QueryWrapper<PermissionRole>().eq("code", DEFAULT_ROLE));
            if (role == null) throw new IllegalStateException("租户默认角色尚未初始化");
            addUserRole(tenantId, userId, role.id);
        } finally { restore(previous); }
    }

    /**
     * 校验平台租户授权权限，读取指定租户获授的权限上限及可选目录，结束后恢复租户上下文。
     *
     * @param tenantId 目标租户标识
     * @return 已授权编码与租户权限目录
     */
    public Map<String, Object> tenantGrants(long tenantId) {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, "platform.tenants.grant"); requireTenant(tenantId);
        Long previous = TenantContext.optional();
        try {
            TenantContext.set(tenantId); List<String> selected = new ArrayList<String>();
            for (TenantPermissionGrant item : grants.selectList(null)) selected.add(item.permissionCode);
            return Map.of("codes", selected, "catalog", tenantCatalog());
        } finally { restore(previous); }
    }

    /**
     * 在租户行锁内替换平台授予租户的权限上限；基础管理权限必须保留，且要满足依赖关系。
     *
     * @param tenantId 目标租户标识
     * @param codes 要授予或校验的权限编码集合
     */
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

    /**
     * 校验平台权限目录查看权限后，查询与系统注册表一致的目录项，包括启用和停用项。
     *
     * @return 按权限平面和排序值排列的权限定义视图
     */
    public List<Map<String, Object>> platformCatalog() {
        ConsoleIdentity actor = ConsoleContext.require(); require(actor, "platform.permissions.read");
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (PermissionDefinition item : definitions.selectList(new QueryWrapper<PermissionDefinition>().orderByAsc("plane").orderByAsc("sort_order").orderByAsc("code")))
            if (valid(item)) result.add(view(item));
        return result;
    }

    /**
     * 校验平台权限维护权限，修改权限名称和启用状态；基础管理权限不能停用。
     *
     * @param code 权限编码
     * @param label 新的权限显示名称
     * @param enabled 是否启用该权限
     */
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

    /**
     * 查询已启用且与系统注册表一致的租户权限目录。
     *
     * @return 可供平台授予租户的权限视图列表
     */
    private List<Map<String, Object>> tenantCatalog() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (PermissionDefinition item : definitions.selectList(new QueryWrapper<PermissionDefinition>()
                .eq("plane", "TENANT").eq("enabled", true).orderByAsc("sort_order").orderByAsc("code")))
            if (valid(item)) result.add(view(item));
        return result;
    }
    /**
     * 获取指定权限平面中已启用且与系统注册表一致的权限编码。
     *
     * @param plane PLATFORM 或 TENANT 权限平面
     * @return 权限编码集合
     */
    private Set<String> enabledCodes(String plane) {
        Set<String> result = new LinkedHashSet<String>();
        for (PermissionDefinition item : definitions.selectList(new QueryWrapper<PermissionDefinition>().eq("plane", plane).eq("enabled", true)))
            if (valid(item)) result.add(item.code);
        return result;
    }
    /**
     * 检查数据库权限编码、所属平面和类型是否与系统注册表一致。
     *
     * @param item 数据库中保存的权限定义
     * @return 注册信息一致时为 true
     */
    private boolean valid(PermissionDefinition item) {
        PermissionRegistry.Item registered = PermissionRegistry.find(item.code);
        return registered != null && registered.plane().equals(item.plane) && registered.kind().equals(item.kind);
    }
    /**
     * 查询角色当前保存的权限编码。
     *
     * @param roleId 当前权限范围内的角色标识
     * @return 该角色的权限编码集合
     */
    private Set<String> codesForRole(long roleId) {
        Set<String> result = new LinkedHashSet<String>();
        for (RolePermission item : rolePermissions.selectList(new QueryWrapper<RolePermission>().eq("role_id", roleId))) result.add(item.permissionCode);
        return result;
    }
    /**
     * 写入一条租户范围内的角色与权限关系。
     *
     * @param tenantId 目标租户标识；0 表示平台权限范围
     * @param roleId 当前权限范围内的角色标识
     * @param code 要赋予角色的权限编码
     */
    private void addRolePermission(long tenantId, long roleId, String code) {
        RolePermission item = new RolePermission(); item.tenantId = tenantId; item.roleId = roleId; item.permissionCode = code; rolePermissions.insert(item);
    }
    /**
     * 写入一条租户范围内的管理端成员与角色关系。
     *
     * @param tenantId 目标租户标识；0 表示平台权限范围
     * @param userId 管理端成员账号标识
     * @param roleId 当前权限范围内的角色标识
     */
    private void addUserRole(long tenantId, long userId, long roleId) {
        UserRole item = new UserRole(); item.tenantId = tenantId; item.userId = userId; item.roleId = roleId; userRoles.insert(item);
    }
    /**
     * 提供旧成员初始化时使用的默认查看和图调试权限编码。
     *
     * @return 默认成员权限编码集合
     */
    private Set<String> defaultMemberPermissions() {
        return Set.of("menu.tenant.graph", "menu.tenant.agents", "menu.tenant.prompts", "menu.tenant.knowledge",
                "menu.tenant.memory", "menu.tenant.docs", "tenant.graph.run", "tenant.agents.read", "tenant.models.read",
                "tenant.prompts.read", "tenant.knowledge.read", "tenant.knowledge.recall", "tenant.memory.read");
    }
    /**
     * 检查权限之间的依赖：维护通常依赖查看，图调试依赖资源查看，租户管理依赖租户查看。
     *
     * @param codes 要授予或校验的权限编码集合
     */
    private void checkDependencies(Set<String> codes) {
        for (String code : codes) {
            if (code.endsWith(".write")) {
                String read = code.substring(0, code.length() - 6) + ".read";
                if (PermissionRegistry.find(read) != null && !codes.contains(read)) throw new IllegalArgumentException("维护权限需要同时授予对应查看权限：" + read);
            }
        }
        if (codes.contains("tenant.tools.bind") && !codes.containsAll(List.of("tenant.agents.write", "tenant.tools.read")))
            throw new IllegalArgumentException("挂载工具需要智能体维护和工具查看权限");
        if (codes.contains("tenant.tools.grant") && !codes.containsAll(List.of("tenant.access.write", "tenant.tools.read")))
            throw new IllegalArgumentException("第三方工具授权需要接入凭据管理和工具查看权限");
        if (codes.contains("tenant.knowledge.recall") && !codes.contains("tenant.knowledge.read"))
            throw new IllegalArgumentException("知识召回需要知识查看权限");
        if (codes.contains("tenant.graph.run") && (!codes.contains("tenant.agents.read")
                || !codes.contains("tenant.knowledge.read") || !codes.contains("tenant.memory.read")))
            throw new IllegalArgumentException("图调试需要智能体、知识库和记忆库查看权限");
        if ((codes.contains("platform.tenants.admin") || codes.contains("platform.tenants.grant"))
                && !codes.contains("platform.tenants.read")) throw new IllegalArgumentException("租户管理操作需要租户查看权限");
    }
    /**
     * 校验请求的权限编码均已注册、无重复且数量不超过 200 项，并保持原顺序。
     *
     * @param codes 要授予或校验的权限编码集合
     * @return 去重校验后的权限编码集合
     */
    private Set<String> normalize(List<String> codes) {
        if (codes == null || codes.size() > 200) throw new IllegalArgumentException("权限列表无效");
        Set<String> result = new LinkedHashSet<String>();
        for (String code : codes) {
            if (code == null || PermissionRegistry.find(code) == null || !result.add(code))
                throw new IllegalArgumentException("权限编码无效或重复");
        }
        return result;
    }
    /**
     * 读取当前租户可见的角色，不存在时拒绝后续操作。
     *
     * @param id 角色标识
     * @return 角色实体
     */
    private PermissionRole role(long id) {
        PermissionRole item = roles.selectById(id);
        if (item == null) throw new IllegalArgumentException("角色不存在或无权访问"); return item;
    }
    /**
     * 根据操作人所属权限范围和用户标识查找成员，禁止跨租户访问。
     *
     * @param actor 已认证的管理端操作人身份
     * @param id 管理端成员账号标识
     * @return 已核验归属的管理端成员
     */
    private AdminUser member(ConsoleIdentity actor, long id) {
        AdminUser item = users.selectOne(new QueryWrapper<AdminUser>().eq("id", id).eq("tenant_id", actor.subjectTenantId()));
        if (item == null) throw new IllegalArgumentException("成员不存在或无权访问"); return item;
    }
    /**
     * 检查目标租户存在，不存在时拒绝平台授权操作。
     *
     * @param id 目标租户标识
     */
    private void requireTenant(long id) { if (tenants.selectById(id) == null) throw new IllegalArgumentException("租户不存在"); }
    /**
     * 锁定租户行；平台范围使用平台管理员行锁，使授权与角色分配串行化。
     *
     * @param tenantId 目标租户标识；0 表示平台权限范围
     */
    private void lockScope(long tenantId) {
        if (tenantId == 0) {
            AdminUser root = users.selectOne(new QueryWrapper<AdminUser>().eq("tenant_id", 0)
                    .eq("role_name", "PLATFORM_ADMIN").orderByAsc("id").last("LIMIT 1 FOR UPDATE"));
            if (root == null) throw new IllegalStateException("平台管理员不存在");
        } else if (tenants.selectOne(new QueryWrapper<Tenant>().eq("id", tenantId).last("FOR UPDATE")) == null)
            throw new IllegalArgumentException("租户不存在");
    }
    /**
     * 计算操作人的当前有效权限并检查指定编码，不满足时拒绝请求。
     *
     * @param actor 已认证的管理端操作人身份
     * @param code 必须具备的权限编码
     */
    private void require(ConsoleIdentity actor, String code) {
        if (!effective(actor).contains(code)) throw new ConsoleAccessDeniedException("当前账号没有操作权限");
    }
    /**
     * 根据操作人所属平台或租户平面拼接角色管理权限编码。
     *
     * @param actor 已认证的管理端操作人身份
     * @param action 权限动作，如 read 或 write
     * @return 对应平面的角色管理权限编码
     */
    private String roleCode(ConsoleIdentity actor, String action) { return (actor.subjectTenantId() == 0 ? "platform.roles." : "tenant.roles.") + action; }
    /**
     * 根据操作人所属平台或租户平面拼接成员管理权限编码。
     *
     * @param actor 已认证的管理端操作人身份
     * @param action 权限动作，如 read 或 write
     * @return 对应平面的成员管理权限编码
     */
    private String memberCode(ConsoleIdentity actor, String action) { return (actor.subjectTenantId() == 0 ? "platform.members." : "tenant.members.") + action; }
    /**
     * 校验角色名称与描述长度，将合法值写入角色对象。
     *
     * @param item 待修改的角色实体
     * @param input 角色名称和描述
     */
    private void apply(PermissionRole item, RoleInput input) {
        if (input == null || input.name() == null || input.name().isBlank() || input.name().trim().length() > 120)
            throw new IllegalArgumentException("角色名称无效");
        if (input.description() != null && input.description().length() > 500) throw new IllegalArgumentException("角色描述过长");
        item.name = input.name().trim(); item.description = input.description() == null ? "" : input.description().trim();
    }
    /**
     * 记录权限变更的操作人、所属范围、目标租户和目标对象。
     *
     * @param actor 已认证的管理端操作人身份
     * @param action 权限动作或审计动作
     * @param tenantId 目标租户标识；0 表示平台权限范围
     * @param targetId 审计目标对象标识，可为空
     */
    private void audit(ConsoleIdentity actor, String action, long tenantId, Long targetId) {
        SecurityAudit event = new SecurityAudit(); event.operatorId = actor.userId(); event.subjectTenantId = actor.subjectTenantId();
        event.targetTenantId = tenantId; event.action = action; event.targetId = targetId; event.createdAt = LocalDateTime.now(); audits.insert(event);
    }
    /**
     * 将权限定义转换为编码、名称、平面、类型、分组和状态视图。
     *
     * @param item 权限定义实体
     * @return 权限定义展示字段
     */
    private Map<String, Object> view(PermissionDefinition item) {
        return Map.of("code", item.code, "label", item.label, "plane", item.plane, "kind", item.kind,
                "group", item.groupName, "enabled", item.enabled);
    }
    /**
     * 将角色实体转换为名称、内置状态和启用状态等展示字段。
     *
     * @param item 角色实体
     * @return 角色展示字段
     */
    private Map<String, Object> view(PermissionRole item) {
        Map<String, Object> result = new LinkedHashMap<String, Object>(); result.put("id", item.id); result.put("code", item.code);
        result.put("name", item.name); result.put("description", item.description); result.put("builtin", item.builtin);
        result.put("enabled", item.enabled); result.put("createdAt", item.createdAt); return result;
    }
    /**
     * 恢复进入权限处理前的线程租户上下文；先前没有上下文时清除。
     *
     * @param previous 进入当前操作前的租户标识，可为空
     */
    private void restore(Long previous) { if (previous == null) TenantContext.clear(); else TenantContext.set(previous); }
}
