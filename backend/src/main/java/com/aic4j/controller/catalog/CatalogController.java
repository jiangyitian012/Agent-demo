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

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 资源目录管理服务。
     */
    public CatalogController(CatalogService service) {
        this.service = service;
    }

    /** 按资源类型查询提示词、智能体或其他配置目录。
     * 接口映射：GET /api/catalog/{type}。该入口将请求参数交给 service.list() 处理。
     *
     * @param type 业务类型或筛选类型。
     * @param parentId parent标识数值。
     * @return 返回符合当前查询条件的记录列表。
     */
    @GetMapping("/{type}")
    public List<?> list(@PathVariable String type, @RequestParam(required = false) Long parentId) {
        return service.list(type, parentId);
    }

    /** 按资源类型创建对应的中台配置。
     * 接口映射：POST /api/catalog/{type}。该入口将请求参数交给 service.save() 处理。
     *
     * @param type 业务类型或筛选类型。
     * @param input 当前请求输入。
     * @return 返回本次处理得到的目录控制器操作对象或结果。
     */
    @PostMapping("/{type}")
    public Object create(@PathVariable String type, @RequestBody JsonNode input) {
        return service.save(type, null, input);
    }

    /** 按资源类型更新指定配置。
     * 接口映射：PUT /api/catalog/{type}/{id}。该入口将请求参数交给 service.save() 处理。
     *
     * @param type 业务类型或筛选类型。
     * @param id 记录标识。
     * @param input 当前请求输入。
     * @return 返回本次处理得到的目录控制器操作对象或结果。
     */
    @PutMapping("/{type}/{id}")
    public Object update(
            @PathVariable String type, @PathVariable Long id, @RequestBody JsonNode input) {
        return service.save(type, id, input);
    }

    /** 按资源类型删除指定配置。
     * 接口映射：DELETE /api/catalog/{type}/{id}。该入口将请求参数交给 service.delete() 处理。
     *
     * @param type 业务类型或筛选类型。
     * @param id 记录标识。
     */
    @DeleteMapping("/{type}/{id}")
    public void delete(@PathVariable String type, @PathVariable Long id) {
        service.delete(type, id);
    }
}
