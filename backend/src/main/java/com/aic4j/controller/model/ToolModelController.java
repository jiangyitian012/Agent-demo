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

    public ToolModelController(ToolModelService service) {
        this.service = service;
    }

    /** 读取语音识别和语音合成模型配置。 */
    @GetMapping
    public List<Map<String, Object>> list() {
        return service.list();
    }

    /** 新增语音能力模型配置。 */
    @PostMapping
    public Map<String, Object> create(@RequestBody JsonNode body) {
        return service.save(null, body);
    }

    /** 更新语音能力模型配置。 */
    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody JsonNode body) {
        return service.save(id, body);
    }

    /** 删除语音能力模型配置。 */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable long id) {
        service.delete(id);
    }

    /** 测试语音能力模型的连通性。 */
    @PostMapping("/{id}/test")
    public Map<String, Object> test(@PathVariable long id) {
        return service.test(id);
    }
}
