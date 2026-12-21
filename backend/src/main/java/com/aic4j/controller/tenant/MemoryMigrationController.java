package com.aic4j.controller.tenant;

import com.aic4j.service.MemoryMigrationService;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 平台管理员核对并迁移原租户的历史记忆。 */
@RestController
@RequestMapping("/api/platform/memory-migrations")
public class MemoryMigrationController {
    private final MemoryMigrationService service;
    public MemoryMigrationController(MemoryMigrationService service) { this.service = service; }
    @GetMapping("/legacy") public Map<String, Object> legacy(
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int pageSize) {
        return service.legacy(page, pageSize);
    }
    @GetMapping("/targets") public Map<String, Object> targets(@RequestParam long tenantId) { return service.targets(tenantId); }
    @PostMapping("/preview") public Map<String, Object> preview(@RequestBody MemoryMigrationService.Plan plan) { return service.preview(plan); }
    @PostMapping public Map<String, Object> migrate(@RequestBody MemoryMigrationService.Plan plan) { return service.migrate(plan); }
}
