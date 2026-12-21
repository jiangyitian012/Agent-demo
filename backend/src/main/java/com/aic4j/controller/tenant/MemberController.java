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
    public MemberController(TenantManagementService service, PermissionService permissions) { this.service = service; this.permissions = permissions; }
    public record MemberRequest(String username, String password, String role) {}
    public record StatusRequest(boolean enabled) {}
    public record PasswordRequest(String password) {}
    public record RolesRequest(List<Long> roleIds) {}
    @GetMapping public List<Map<String, Object>> list() { return service.members(); }
    @PostMapping public Map<String, Object> create(@RequestBody MemberRequest input) {
        return service.createMember(input.username(), input.password(), input.role());
    }
    @PutMapping("/{id}/status") public void status(@PathVariable long id, @RequestBody StatusRequest input) {
        service.setMemberEnabled(id, input.enabled());
    }
    @PostMapping("/{id}/password") public void password(@PathVariable long id, @RequestBody PasswordRequest input) {
        service.resetPassword(id, input.password());
    }
    @GetMapping("/{id}/roles") public List<Long> roles(@PathVariable long id) { return permissions.userRoles(id); }
    @PutMapping("/{id}/roles") public void roles(@PathVariable long id, @RequestBody RolesRequest input) { permissions.setUserRoles(id, input.roleIds()); }
}
