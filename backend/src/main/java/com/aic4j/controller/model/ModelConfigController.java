package com.aic4j.controller.model;

import com.aic4j.service.ModelConfigService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 模型配置及连通性测试入口，响应不包含密钥。 */
@RestController
@RequestMapping("/api/model-configs")
public class ModelConfigController {
    private final ModelConfigService service;

    public ModelConfigController(ModelConfigService service) {
        this.service = service;
    }

    /** 读取模型连接配置；响应不包含密钥明文。 */
    @GetMapping
    public List<Map<String, Object>> list() {
        return service.list();
    }

    /** 创建模型连接配置并加密保存服务商密钥。 */
    @PostMapping
    public Map<String, Object> create(@RequestBody ModelConfigService.Input input) {
        return service.save(null, input);
    }

    /** 更新模型连接配置并加密保存服务商密钥。 */
    @PutMapping("/{id}")
    public Map<String, Object> update(
            @PathVariable Long id, @RequestBody ModelConfigService.Input input) {
        return service.save(id, input);
    }

    /** 删除未被智能体使用的模型连接配置。 */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        service.delete(id);
    }

    /** 使用已保存的密钥测试模型连通性。 */
    @PostMapping("/{id}/test")
    public Map<String, Object> test(@PathVariable Long id) {
        return service.test(id);
    }
}
