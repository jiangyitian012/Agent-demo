package com.aic4j.service;

import com.aic4j.security.ConsoleIdentity;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 管理端角色、权限目录与租户授权上限。 */
public interface PermissionService {
    record RoleInput(String name, String description) {}
    Set<String> effective(ConsoleIdentity identity);
    void initializeTenant(long tenantId);
    List<Map<String, Object>> catalog(String plane);
    List<Map<String, Object>> roles();
    Map<String, Object> createRole(RoleInput input);
    Map<String, Object> updateRole(long roleId, RoleInput input);
    void deleteRole(long roleId);
    Map<String, Object> rolePermissions(long roleId);
    void setRolePermissions(long roleId, List<String> codes);
    List<Long> userRoles(long userId);
    void setUserRoles(long userId, List<Long> roleIds);
    Map<String, Object> tenantGrants(long tenantId);
    void setTenantGrants(long tenantId, List<String> codes);
    List<Map<String, Object>> platformCatalog();
    void updateDefinition(String code, String label, boolean enabled);
    void assignDefaultRole(long tenantId, long userId);
}
