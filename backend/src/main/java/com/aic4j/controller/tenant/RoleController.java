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
    public RoleController(PermissionService service) { this.service = service; }
    public record Grants(List<String> codes) {}
    @GetMapping public List<Map<String, Object>> list() { return service.roles(); }
    @GetMapping("/catalog") public List<Map<String, Object>> catalog() { return service.catalog(null); }
    @PostMapping public Map<String, Object> create(@RequestBody PermissionService.RoleInput input) { return service.createRole(input); }
    @PutMapping("/{id}") public Map<String, Object> update(@PathVariable long id, @RequestBody PermissionService.RoleInput input) { return service.updateRole(id, input); }
    @DeleteMapping("/{id}") public void delete(@PathVariable long id) { service.deleteRole(id); }
    @GetMapping("/{id}/permissions") public Map<String, Object> permissions(@PathVariable long id) { return service.rolePermissions(id); }
    @PutMapping("/{id}/permissions") public void permissions(@PathVariable long id, @RequestBody Grants input) { service.setRolePermissions(id, input.codes()); }
}
