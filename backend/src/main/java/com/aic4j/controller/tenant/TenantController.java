package com.aic4j.controller.tenant;

import com.aic4j.service.TenantManagementService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 平台租户创建、停用与恢复入口。 */
@RestController
@RequestMapping("/api/platform/tenants")
public class TenantController {
    private final TenantManagementService service;
    /**
     * 注入平台租户和管理员账号管理服务。
     * @param service 租户及管理端成员管理服务。
     */
    public TenantController(TenantManagementService service) { this.service = service; }
    /**
     * 新建租户及初始管理员的请求。
     *
     * @param code 租户唯一编码
     * @param name 租户显示名称
     * @param adminUsername 初始管理员登录账号
     * @param adminPassword 初始管理员密码
     */
    public record CreateRequest(String code, String name, String adminUsername, String adminPassword) {}
    /**
     * 修改租户或管理员账号启用状态的请求。
     *
     * @param enabled 是否启用
     */
    public record StatusRequest(boolean enabled) {}
    /**
     * 创建租户管理员账号的请求。
     *
     * @param username 管理员登录账号
     * @param password 初始登录密码
     */
    public record AdminRequest(String username, String password) {}
    /**
     * 平台重置租户管理员密码的请求。
     *
     * @param password 符合密码策略的新密码
     */
    public record PasswordRequest(String password) {}
    /**
     * 查询平台可见的租户列表。
     * 接口映射：GET /api/platform/tenants。该入口将请求参数交给 service.tenants() 处理。
     *
     * @return 租户名称、编码和启用状态列表
     */
    @GetMapping public List<Map<String, Object>> list() { return service.tenants(); }
    /**
     * 创建租户、初始化其权限并建立初始管理员账号。
     * 接口映射：POST /api/platform/tenants。该入口将请求参数交给 service.createTenant() 处理。
     *
     * @param input 租户信息与初始管理员账号、密码
     * @return 新建租户的展示信息
     */
    @PostMapping public Map<String, Object> create(@RequestBody CreateRequest input) {
        return service.createTenant(input.code(), input.name(), input.adminUsername(), input.adminPassword());
    }
    /**
     * 启用或停用指定租户，原有租户数据继续保留。
     * 接口映射：PUT /api/platform/tenants/{id}/status。该入口将请求参数交给 service.setTenantEnabled() 处理。
     *
     * @param id 目标租户标识
     * @param input 目标启用状态
     */
    @PutMapping("/{id}/status") public void status(@PathVariable long id, @RequestBody StatusRequest input) {
        service.setTenantEnabled(id, input.enabled());
    }
    /**
     * 查询指定租户的管理员账号。
     * 接口映射：GET /api/platform/tenants/{id}/admins。该入口将请求参数交给 service.tenantAdmins() 处理。
     *
     * @param id 目标租户标识
     * @return 不包含密码的租户管理员账号列表
     */
    @GetMapping("/{id}/admins") public List<Map<String, Object>> admins(@PathVariable long id) { return service.tenantAdmins(id); }
    /**
     * 为指定租户创建管理员账号，首次登录需要修改初始密码。
     * 接口映射：POST /api/platform/tenants/{id}/admins。该入口将请求参数交给 service.createTenantAdmin() 处理。
     *
     * @param id 目标租户标识
     * @param input 管理员账号和初始密码
     * @return 不包含密码的管理员账号视图
     */
    @PostMapping("/{id}/admins") public Map<String, Object> createAdmin(@PathVariable long id, @RequestBody AdminRequest input) { return service.createTenantAdmin(id, input.username(), input.password()); }
    /**
     * 修改租户管理员启用状态；服务会保留至少一个启用的管理员。
     * 接口映射：PUT /api/platform/tenants/{id}/admins/{userId}/status。该入口将请求参数交给 service.setTenantAdminEnabled() 处理。
     *
     * @param id 目标租户标识
     * @param userId 管理端管理员账号标识
     * @param input 目标启用状态
     */
    @PutMapping("/{id}/admins/{userId}/status") public void adminStatus(@PathVariable long id, @PathVariable long userId, @RequestBody StatusRequest input) { service.setTenantAdminEnabled(id, userId, input.enabled()); }
    /**
     * 重置指定租户管理员的密码，并使其原会话失效。
     * 接口映射：POST /api/platform/tenants/{id}/admins/{userId}/password。该入口将请求参数交给 service.resetTenantAdminPassword() 处理。
     *
     * @param id 目标租户标识
     * @param userId 管理端管理员账号标识
     * @param input 管理员新密码
     */
    @PostMapping("/{id}/admins/{userId}/password") public void adminPassword(@PathVariable long id, @PathVariable long userId, @RequestBody PasswordRequest input) { service.resetTenantAdminPassword(id, userId, input.password()); }
}
