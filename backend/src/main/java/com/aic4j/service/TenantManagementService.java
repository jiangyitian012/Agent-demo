package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 平台租户和当前工作区成员管理。 */
public interface TenantManagementService {
    /**
     * 返回当前身份可进入的工作区；平台身份返回平台工作区，租户身份仅返回自身启用的租户。
     *
     * @return 当前身份可用的工作区视图列表
     */
    List<Map<String, Object>> workspaces();
    /**
     * 校验平台租户查看权限，按标识升序查询租户。
     *
     * @return 租户名称、编码和启用状态列表
     */
    List<Map<String, Object>> tenants();
    /**
     * 校验平台权限及租户编码唯一性，在事务中创建租户、初始化权限并创建租户管理员。
     *
     * @param code 新租户的唯一编码
     * @param name 租户显示名称
     * @param admin 新租户的管理员登录账号
     * @param password 符合密码策略的初始密码或重置密码
     * @return 新建租户视图
     */
    Map<String, Object> createTenant(String code, String name, String admin, String password);
    /**
     * 锁定租户后修改启用状态并记录审计；保留租户原有数据。
     *
     * @param id 租户标识
     * @param enabled 是否启用目标记录
     */
    void setTenantEnabled(long id, boolean enabled);
    /**
     * 校验平台租户管理员管理权限，查询指定租户的管理员账号。
     *
     * @param tenantId 目标租户标识
     * @return 租户管理员账号视图列表
     */
    List<Map<String, Object>> tenantAdmins(long tenantId);
    /**
     * 锁定可用租户并创建管理员账号，首次登录须修改密码。
     *
     * @param tenantId 目标租户标识
     * @param username 管理端登录账号
     * @param password 符合密码策略的初始密码或重置密码
     * @return 新建管理员的非敏感账号视图
     */
    Map<String, Object> createTenantAdmin(long tenantId, String username, String password);
    /**
     * 修改租户管理员启用状态，要求至少保留一个启用管理员；同步更新凭据版本并清除该账号会话。
     *
     * @param tenantId 目标租户标识
     * @param userId 管理端账号标识
     * @param enabled 是否启用目标记录
     */
    void setTenantAdminEnabled(long tenantId, long userId, boolean enabled);
    /**
     * 重置租户管理员密码、要求下次登录修改，并清除锁定状态及原有会话。
     *
     * @param tenantId 目标租户标识
     * @param userId 管理端账号标识
     * @param password 符合密码策略的初始密码或重置密码
     */
    void resetTenantAdminPassword(long tenantId, long userId, String password);
    /**
     * 校验当前权限范围的成员查看权限，列出当前工作区账号。
     *
     * @return 不包含密码的账号视图列表
     */
    List<Map<String, Object>> members();
    /**
     * 校验当前权限范围的成员维护权限，只允许创建该范围的普通成员账号。
     *
     * @param username 管理端登录账号
     * @param password 符合密码策略的初始密码或重置密码
     * @param role 可选账号类型；必须与当前范围的普通成员类型一致
     * @return 新建成员的非敏感账号视图
     */
    Map<String, Object> createMember(String username, String password, String role);
    /**
     * 锁定当前范围并修改普通成员启用状态，同时更新凭据版本、清除原会话并记录审计。
     *
     * @param id 普通成员账号标识
     * @param enabled 是否启用目标记录
     */
    void setMemberEnabled(long id, boolean enabled);
    /**
     * 重置当前范围普通成员的密码，要求下次登录修改，并清除锁定状态及原有会话。
     *
     * @param id 普通成员账号标识
     * @param password 符合密码策略的初始密码或重置密码
     */
    void resetPassword(long id, String password);
}
