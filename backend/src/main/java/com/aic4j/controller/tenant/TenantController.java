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
    public TenantController(TenantManagementService service) { this.service = service; }
    public record CreateRequest(String code, String name, String adminUsername, String adminPassword) {}
    public record StatusRequest(boolean enabled) {}
    public record AdminRequest(String username, String password) {}
    public record PasswordRequest(String password) {}
    @GetMapping public List<Map<String, Object>> list() { return service.tenants(); }
    @PostMapping public Map<String, Object> create(@RequestBody CreateRequest input) {
        return service.createTenant(input.code(), input.name(), input.adminUsername(), input.adminPassword());
    }
    @PutMapping("/{id}/status") public void status(@PathVariable long id, @RequestBody StatusRequest input) {
        service.setTenantEnabled(id, input.enabled());
    }
    @GetMapping("/{id}/admins") public List<Map<String, Object>> admins(@PathVariable long id) { return service.tenantAdmins(id); }
    @PostMapping("/{id}/admins") public Map<String, Object> createAdmin(@PathVariable long id, @RequestBody AdminRequest input) { return service.createTenantAdmin(id, input.username(), input.password()); }
    @PutMapping("/{id}/admins/{userId}/status") public void adminStatus(@PathVariable long id, @PathVariable long userId, @RequestBody StatusRequest input) { service.setTenantAdminEnabled(id, userId, input.enabled()); }
    @PostMapping("/{id}/admins/{userId}/password") public void adminPassword(@PathVariable long id, @PathVariable long userId, @RequestBody PasswordRequest input) { service.resetTenantAdminPassword(id, userId, input.password()); }
}
