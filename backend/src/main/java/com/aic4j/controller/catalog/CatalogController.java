package com.aic4j.controller.catalog;

import com.aic4j.service.CatalogService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import org.springframework.web.bind.annotation.*;

/** 控制台资源管理接口。 */
@RestController
@RequestMapping("/api/catalog")
public class CatalogController {
    private final CatalogService service;

    public CatalogController(CatalogService service) {
        this.service = service;
    }

    /** 按资源类型查询提示词、智能体或其他配置目录。 */
    @GetMapping("/{type}")
    public List<?> list(@PathVariable String type, @RequestParam(required = false) Long parentId) {
        return service.list(type, parentId);
    }

    /** 按资源类型创建对应的中台配置。 */
    @PostMapping("/{type}")
    public Object create(@PathVariable String type, @RequestBody JsonNode input) {
        return service.save(type, null, input);
    }

    /** 按资源类型更新指定配置。 */
    @PutMapping("/{type}/{id}")
    public Object update(
            @PathVariable String type, @PathVariable Long id, @RequestBody JsonNode input) {
        return service.save(type, id, input);
    }

    /** 按资源类型删除指定配置。 */
    @DeleteMapping("/{type}/{id}")
    public void delete(@PathVariable String type, @PathVariable Long id) {
        service.delete(type, id);
    }
}
