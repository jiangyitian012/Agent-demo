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
    public PermissionController(PermissionService service) { this.service = service; }
    public record Grants(List<String> codes) {}
    public record Definition(String label, boolean enabled) {}
    @GetMapping("/permissions") public List<Map<String, Object>> catalog() { return service.platformCatalog(); }
    @PutMapping("/permissions/{code}") public void update(@PathVariable String code, @RequestBody Definition input) { service.updateDefinition(code, input.label(), input.enabled()); }
    @GetMapping("/tenants/{id}/permissions") public Map<String, Object> grants(@PathVariable long id) { return service.tenantGrants(id); }
    @PutMapping("/tenants/{id}/permissions") public void grants(@PathVariable long id, @RequestBody Grants input) { service.setTenantGrants(id, input.codes()); }
}
