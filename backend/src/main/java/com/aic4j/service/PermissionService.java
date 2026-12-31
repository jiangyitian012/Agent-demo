package com.aic4j.service;

import com.aic4j.security.ConsoleIdentity;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 管理端角色、权限目录与租户授权上限。 */
public interface PermissionService {
    /**
     * 创建或修改角色时提交的名称及描述。
     *
     * @param name 角色显示名称
     * @param description 角色用途说明
     */
    record RoleInput(String name, String description) {}
    /**
     * 计算身份的有效权限：租户受平台授权上限限制，普通成员还需匹配启用角色的权限。
     *
     * @param identity 已认证的管理端身份
     * @return 有效权限编码集合
     */
    Set<String> effective(ConsoleIdentity identity);

    /** 第三方没有控制台成员身份，执行工具仍受当前租户的权限上限和平台开关约束。 */
    boolean tenantAllows(String code);
    /**
     * 为尚未初始化的租户建立默认权限上限、默认成员角色与历史成员分配。
     *
     * @param tenantId 目标租户标识
     */
    void initializeTenant(long tenantId);
    /**
     * 查看当前身份所在权限平面且自身有权查看的已启用权限目录。
     *
     * @param plane 可选的权限平面，须与当前身份所在平面一致
     * @return 权限定义视图列表
     */
    List<Map<String, Object>> catalog(String plane);
    /**
     * 查看当前权限范围的角色。
     *
     * @return 角色视图列表
     */
    List<Map<String, Object>> roles();
    /**
     * 创建自定义角色，要求当前身份有角色维护权限。
     *
     * @param input 角色名称及描述
     * @return 新建角色视图
     */
    Map<String, Object> createRole(RoleInput input);
    /**
     * 修改自定义角色名称和描述，内置角色不可修改。
     *
     * @param roleId 角色标识
     * @param input 角色名称及描述
     * @return 更新后的角色视图
     */
    Map<String, Object> updateRole(long roleId, RoleInput input);
    /**
     * 删除未分配成员的自定义角色及其权限关系。
     *
     * @param roleId 角色标识
     */
    void deleteRole(long roleId);
    /**
     * 查询指定角色当前分配的权限编码。
     *
     * @param roleId 角色标识
     * @return 包含 codes 列表的结果
     */
    Map<String, Object> rolePermissions(long roleId);
    /**
     * 替换自定义角色权限，授权范围不得超出操作人有效权限且须满足依赖。
     *
     * @param roleId 角色标识
     * @param codes 待授予的权限编码列表
     */
    void setRolePermissions(long roleId, List<String> codes);
    /**
     * 查询当前权限范围内指定成员已分配的角色。
     *
     * @param userId 管理端成员账号标识
     * @return 成员角色标识列表
     */
    List<Long> userRoles(long userId);
    /**
     * 替换普通成员的角色，校验角色启用状态、归属及操作人授权上限。
     *
     * @param userId 管理端成员账号标识
     * @param roleIds 待分配的角色标识列表
     */
    void setUserRoles(long userId, List<Long> roleIds);
    /**
     * 查看平台已授予指定租户的权限上限及可选权限目录。
     *
     * @param tenantId 目标租户标识
     * @return 已授权编码和租户权限目录
     */
    Map<String, Object> tenantGrants(long tenantId);
    /**
     * 替换租户权限上限，保留基础管理能力并检查权限依赖。
     *
     * @param tenantId 目标租户标识
     * @param codes 待授予的权限编码列表
     */
    void setTenantGrants(long tenantId, List<String> codes);
    /**
     * 查看平台和租户权限目录中与注册表一致的权限。
     *
     * @return 权限定义视图列表
     */
    List<Map<String, Object>> platformCatalog();
    /**
     * 修改已注册权限的显示名称和启用状态；基础管理权限不能停用。
     *
     * @param code 权限编码
     * @param label 权限显示名称
     * @param enabled 是否启用该权限
     */
    void updateDefinition(String code, String label, boolean enabled);
    /**
     * 将目标租户的默认成员角色分配给指定账号。
     *
     * @param tenantId 目标租户标识
     * @param userId 管理端成员账号标识
     */
    void assignDefaultRole(long tenantId, long userId);
}
