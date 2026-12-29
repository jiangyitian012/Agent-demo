package com.aic4j.controller.tenant;

import com.aic4j.service.TenantManagementService;
import com.aic4j.service.PermissionService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 当前工作区的成员管理入口。 */
@RestController
@RequestMapping("/api/members")
public class MemberController {
    private final TenantManagementService service;
    private final PermissionService permissions;
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 租户及管理端成员管理服务。
     * @param permissions 计算角色、租户授权与有效权限的服务。
     */
    public MemberController(TenantManagementService service, PermissionService permissions) { this.service = service; this.permissions = permissions; }
    /**
     * 请求数据对象，承载接口输入参数。
     */
    public record MemberRequest(String username, String password, String role) {}
    /**
     * 请求数据对象，承载接口输入参数。
     */
    public record StatusRequest(boolean enabled) {}
    /**
     * 密码修改请求参数。
     */
    public record PasswordRequest(String password) {}
    /**
     * 请求数据对象，承载接口输入参数。
     */
    public record RolesRequest(List<Long> roleIds) {}
    /**
     * 查询当前组件管理的数据列表。
     * 接口映射：GET /api/members。该入口将请求参数交给 service.members() 处理。
     *
     * @return 返回符合当前查询条件的记录列表。
     */
    @GetMapping public List<Map<String, Object>> list() { return service.members(); }
    /**
     * 创建或保存成员控制器操作，并返回操作结果。
     * 接口映射：POST /api/members。该入口将请求参数交给 service.createMember() 处理。
     *
     * @param input 当前请求输入。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping public Map<String, Object> create(@RequestBody MemberRequest input) {
        return service.createMember(input.username(), input.password(), input.role());
    }
    /**
     * 处理状态相关数据，并返回处理结果。
     * 接口映射：PUT /api/members/{id}/status。该入口将请求参数交给 service.setMemberEnabled() 处理。
     *
     * @param id 记录标识。
     * @param input 当前请求输入。
     */
    @PutMapping("/{id}/status") public void status(@PathVariable long id, @RequestBody StatusRequest input) {
        service.setMemberEnabled(id, input.enabled());
    }
    /**
     * 处理密码相关数据，并返回处理结果。
     * 接口映射：POST /api/members/{id}/password。该入口将请求参数交给 service.resetPassword() 处理。
     *
     * @param id 记录标识。
     * @param input 当前请求输入。
     */
    @PostMapping("/{id}/password") public void password(@PathVariable long id, @RequestBody PasswordRequest input) {
        service.resetPassword(id, input.password());
    }
    /**
     * 查询角色列表。
     * 接口映射：GET /api/members/{id}/roles。
     *
     * @param id 记录标识。
     * @return 返回符合当前查询条件的记录列表。
     */
    @GetMapping("/{id}/roles") public List<Long> roles(@PathVariable long id) { return permissions.userRoles(id); }
    /**
     * 查询角色列表。
     * 接口映射：PUT /api/members/{id}/roles。
     *
     * @param id 记录标识。
     * @param input 当前请求输入。
     */
    @PutMapping("/{id}/roles") public void roles(@PathVariable long id, @RequestBody RolesRequest input) { permissions.setUserRoles(id, input.roleIds()); }
}
