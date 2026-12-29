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

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 对话模型配置管理服务。
     */
    public ModelConfigController(ModelConfigService service) {
        this.service = service;
    }

    /** 读取模型连接配置；响应不包含密钥明文。
     * 接口映射：GET /api/model-configs。该入口将请求参数交给 service.list() 处理。
     *
     * @return 返回符合当前查询条件的记录列表。
     */
    @GetMapping
    public List<Map<String, Object>> list() {
        return service.list();
    }

    /** 创建模型连接配置并加密保存服务商密钥。
     * 接口映射：POST /api/model-configs。该入口将请求参数交给 service.save() 处理。
     *
     * @param input 当前请求输入。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping
    public Map<String, Object> create(@RequestBody ModelConfigService.Input input) {
        return service.save(null, input);
    }

    /** 更新模型连接配置并加密保存服务商密钥。
     * 接口映射：PUT /api/model-configs/{id}。该入口将请求参数交给 service.save() 处理。
     *
     * @param id 记录标识。
     * @param input 当前请求输入。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PutMapping("/{id}")
    public Map<String, Object> update(
            @PathVariable Long id, @RequestBody ModelConfigService.Input input) {
        return service.save(id, input);
    }

    /** 删除未被智能体使用的模型连接配置。
     * 接口映射：DELETE /api/model-configs/{id}。该入口将请求参数交给 service.delete() 处理。
     *
     * @param id 记录标识。
     */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        service.delete(id);
    }

    /** 使用已保存的密钥测试模型连通性。
     * 接口映射：POST /api/model-configs/{id}/test。该入口将请求参数交给 service.test() 处理。
     *
     * @param id 记录标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping("/{id}/test")
    public Map<String, Object> test(@PathVariable Long id) {
        return service.test(id);
    }
}
