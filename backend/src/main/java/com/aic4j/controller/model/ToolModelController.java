package com.aic4j.controller.model;

import com.aic4j.service.ToolModelService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 多模态模型配置与连通性测试。 */
@RestController
@RequestMapping("/api/tool-models")
public class ToolModelController {
    private final ToolModelService service;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 语音和文档识别等工具模型服务。
     */
    public ToolModelController(ToolModelService service) {
        this.service = service;
    }

    /** 读取语音识别和语音合成模型配置。
     * 接口映射：GET /api/tool-models。该入口将请求参数交给 service.list() 处理。
     *
     * @return 返回符合当前查询条件的记录列表。
     */
    @GetMapping
    public List<Map<String, Object>> list() {
        return service.list();
    }

    /** 新增语音能力模型配置。
     * 接口映射：POST /api/tool-models。该入口将请求参数交给 service.save() 处理。
     *
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping
    public Map<String, Object> create(@RequestBody JsonNode body) {
        return service.save(null, body);
    }

    /** 更新语音能力模型配置。
     * 接口映射：PUT /api/tool-models/{id}。该入口将请求参数交给 service.save() 处理。
     *
     * @param id 记录标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody JsonNode body) {
        return service.save(id, body);
    }

    /** 删除语音能力模型配置。
     * 接口映射：DELETE /api/tool-models/{id}。该入口将请求参数交给 service.delete() 处理。
     *
     * @param id 记录标识。
     */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable long id) {
        service.delete(id);
    }

    /** 测试语音能力模型的连通性。
     * 接口映射：POST /api/tool-models/{id}/test。该入口将请求参数交给 service.test() 处理。
     *
     * @param id 记录标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping("/{id}/test")
    public Map<String, Object> test(@PathVariable long id) {
        return service.test(id);
    }
}
