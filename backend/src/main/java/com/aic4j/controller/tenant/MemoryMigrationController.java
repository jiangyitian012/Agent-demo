package com.aic4j.controller.tenant;

import com.aic4j.service.MemoryMigrationService;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 平台管理员核对并迁移原租户的历史记忆。 */
@RestController
@RequestMapping("/api/platform/memory-migrations")
public class MemoryMigrationController {
    private final MemoryMigrationService service;
    /**
     * 注入历史记忆归属迁移服务。
     * @param service 历史长期记忆归属迁移服务。
     */
    public MemoryMigrationController(MemoryMigrationService service) { this.service = service; }
    /**
     * 分页查看历史租户中尚未归入第三方实体命名空间的记忆。
     * 接口映射：GET /api/platform/memory-migrations/legacy。该入口将请求参数交给 service.legacy() 处理。
     *
     * @param page 页码，未提供时为 1
     * @param pageSize 每页条数，未提供时为 20
     * @return 原始实体、记忆内容、规则及分页信息
     */
    @GetMapping("/legacy") public Map<String, Object> legacy(
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int pageSize) {
        return service.legacy(page, pageSize);
    }
    /**
     * 查询指定目标租户可用于迁移的记忆库、规则和接入凭据。
     * 接口映射：GET /api/platform/memory-migrations/targets。该入口将请求参数交给 service.targets() 处理。
     *
     * @param tenantId 目标租户标识
     * @return 可选记忆库、规则和有效接入凭据
     */
    @GetMapping("/targets") public Map<String, Object> targets(@RequestParam long tenantId) { return service.targets(tenantId); }
    /**
     * 预览单条记忆的迁移目标与来源指纹，不执行复制。
     * 接口映射：POST /api/platform/memory-migrations/preview。该入口将请求参数交给 service.preview() 处理。
     *
     * @param plan 包含来源条目、目标租户、规则、凭据和实体的迁移计划
     * @return 迁移预览、来源指纹和是否已迁移的信息
     */
    @PostMapping("/preview") public Map<String, Object> preview(@RequestBody MemoryMigrationService.Plan plan) { return service.preview(plan); }
    /**
     * 提交已核对的单条历史记忆迁移，服务会复核来源指纹并避免重复复制。
     * 接口映射：POST /api/platform/memory-migrations。该入口将请求参数交给 service.migrate() 处理。
     *
     * @param plan 包含预览指纹和目标信息的迁移计划
     * @return 目标条目标识、迁移记录及是否已经迁移的状态
     */
    @PostMapping public Map<String, Object> migrate(@RequestBody MemoryMigrationService.Plan plan) { return service.migrate(plan); }
}
