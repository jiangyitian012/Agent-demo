package com.aic4j.controller.tenant;

import com.aic4j.service.PermissionService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 平台维护权限目录和各租户的能力上限。 */
@RestController
@RequestMapping("/api/platform")
public class PermissionController {
    private final PermissionService service;
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 计算角色、租户授权与有效权限的服务。
     */
    public PermissionController(PermissionService service) { this.service = service; }
    /**
     * 不可变数据记录，承载授权相关字段。
     */
    public record Grants(List<String> codes) {}
    /**
     * 不可变数据记录，承载定义相关字段。
     */
    public record Definition(String label, boolean enabled) {}
    /**
     * 处理目录相关数据，并返回处理结果。
     * 接口映射：GET /api/platform/permissions。该入口将请求参数交给 service.platformCatalog() 处理。
     *
     * @return 返回查询得到的目录列表。
     */
    @GetMapping("/permissions") public List<Map<String, Object>> catalog() { return service.platformCatalog(); }
    /**
     * 更新权限控制器操作并返回处理结果。
     * 接口映射：PUT /api/platform/permissions/{code}。该入口将请求参数交给 service.updateDefinition() 处理。
     *
     * @param code 业务编码。
     * @param input 当前请求输入。
     */
    @PutMapping("/permissions/{code}") public void update(@PathVariable String code, @RequestBody Definition input) { service.updateDefinition(code, input.label(), input.enabled()); }
    /**
     * 处理授权相关数据，并返回处理结果。
     * 接口映射：GET /api/platform/tenants/{id}/permissions。该入口将请求参数交给 service.tenantGrants() 处理。
     *
     * @param id 记录标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    @GetMapping("/tenants/{id}/permissions") public Map<String, Object> grants(@PathVariable long id) { return service.tenantGrants(id); }
    /**
     * 处理授权相关数据，并返回处理结果。
     * 接口映射：PUT /api/platform/tenants/{id}/permissions。该入口将请求参数交给 service.setTenantGrants() 处理。
     *
     * @param id 记录标识。
     * @param input 当前请求输入。
     */
    @PutMapping("/tenants/{id}/permissions") public void grants(@PathVariable long id, @RequestBody Grants input) { service.setTenantGrants(id, input.codes()); }
}
