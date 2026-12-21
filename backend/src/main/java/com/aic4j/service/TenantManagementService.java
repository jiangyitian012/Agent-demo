package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 平台租户和当前工作区成员管理。 */
public interface TenantManagementService {
    List<Map<String, Object>> workspaces();
    List<Map<String, Object>> tenants();
    Map<String, Object> createTenant(String code, String name, String admin, String password);
    void setTenantEnabled(long id, boolean enabled);
    List<Map<String, Object>> tenantAdmins(long tenantId);
    Map<String, Object> createTenantAdmin(long tenantId, String username, String password);
    void setTenantAdminEnabled(long tenantId, long userId, boolean enabled);
    void resetTenantAdminPassword(long tenantId, long userId, String password);
    List<Map<String, Object>> members();
    Map<String, Object> createMember(String username, String password, String role);
    void setMemberEnabled(long id, boolean enabled);
    void resetPassword(long id, String password);
}
