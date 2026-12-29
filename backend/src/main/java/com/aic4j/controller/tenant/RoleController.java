package com.aic4j.controller.tenant;

import com.aic4j.service.PermissionService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 当前平台或租户范围内的角色及授权管理。 */
@RestController
@RequestMapping("/api/roles")
public class RoleController {
    private final PermissionService service;
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 计算角色、租户授权与有效权限的服务。
     */
    public RoleController(PermissionService service) { this.service = service; }
    /**
     * 不可变数据记录，承载授权相关字段。
     */
    public record Grants(List<String> codes) {}
    /**
     * 查询当前组件管理的数据列表。
     * 接口映射：GET /api/roles。该入口将请求参数交给 service.roles() 处理。
     *
     * @return 返回符合当前查询条件的记录列表。
     */
    @GetMapping public List<Map<String, Object>> list() { return service.roles(); }
    /**
     * 处理目录相关数据，并返回处理结果。
     * 接口映射：GET /api/roles/catalog。该入口将请求参数交给 service.catalog() 处理。
     *
     * @return 返回查询得到的目录列表。
     */
    @GetMapping("/catalog") public List<Map<String, Object>> catalog() { return service.catalog(null); }
    /**
     * 创建或保存角色控制器操作，并返回操作结果。
     * 接口映射：POST /api/roles。该入口将请求参数交给 service.createRole() 处理。
     *
     * @param input 当前请求输入。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping public Map<String, Object> create(@RequestBody PermissionService.RoleInput input) { return service.createRole(input); }
    /**
     * 更新角色控制器操作并返回处理结果。
     * 接口映射：PUT /api/roles/{id}。该入口将请求参数交给 service.updateRole() 处理。
     *
     * @param id 记录标识。
     * @param input 当前请求输入。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PutMapping("/{id}") public Map<String, Object> update(@PathVariable long id, @RequestBody PermissionService.RoleInput input) { return service.updateRole(id, input); }
    /**
     * 删除或清理角色控制器操作。
     * 接口映射：DELETE /api/roles/{id}。该入口将请求参数交给 service.deleteRole() 处理。
     *
     * @param id 记录标识。
     */
    @DeleteMapping("/{id}") public void delete(@PathVariable long id) { service.deleteRole(id); }
    /**
     * 查询权限列表。
     * 接口映射：GET /api/roles/{id}/permissions。该入口将请求参数交给 service.rolePermissions() 处理。
     *
     * @param id 记录标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    @GetMapping("/{id}/permissions") public Map<String, Object> permissions(@PathVariable long id) { return service.rolePermissions(id); }
    /**
     * 查询权限列表。
     * 接口映射：PUT /api/roles/{id}/permissions。该入口将请求参数交给 service.setRolePermissions() 处理。
     *
     * @param id 记录标识。
     * @param input 当前请求输入。
     */
    @PutMapping("/{id}/permissions") public void permissions(@PathVariable long id, @RequestBody Grants input) { service.setRolePermissions(id, input.codes()); }
}
