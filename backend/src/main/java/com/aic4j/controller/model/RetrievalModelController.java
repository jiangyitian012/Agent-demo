package com.aic4j.controller.model;

import com.aic4j.service.RetrievalModelService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 向量模型、重排序模型和本地向量存储配置。 */
@RestController
@RequestMapping("/api/retrieval-models")
public class RetrievalModelController {
    private final RetrievalModelService service;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 向量、重排序模型和向量数据库调用服务。
     */
    public RetrievalModelController(RetrievalModelService service) {
        this.service = service;
    }

    /** 读取向量化和重排序模型配置。
     * 接口映射：GET /api/retrieval-models。该入口将请求参数交给 service.list() 处理。
     *
     * @return 返回符合当前查询条件的记录列表。
     */
    @GetMapping
    public List<Map<String, Object>> list() {
        return service.list();
    }

    /** 新增向量化或重排序模型配置。
     * 接口映射：POST /api/retrieval-models。该入口将请求参数交给 service.save() 处理。
     *
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping
    public Map<String, Object> create(@RequestBody JsonNode body) {
        return service.save(null, body);
    }

    /** 更新向量化或重排序模型配置。
     * 接口映射：PUT /api/retrieval-models/{id}。该入口将请求参数交给 service.save() 处理。
     *
     * @param id 记录标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody JsonNode body) {
        return service.save(id, body);
    }

    /** 删除未被知识库或记忆库使用的检索模型配置。
     * 接口映射：DELETE /api/retrieval-models/{id}。该入口将请求参数交给 service.delete() 处理。
     *
     * @param id 记录标识。
     */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable long id) {
        service.delete(id);
    }

    /** 测试向量化或重排序模型连通性。
     * 接口映射：POST /api/retrieval-models/{id}/test。该入口将请求参数交给 service.test() 处理。
     *
     * @param id 记录标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping("/{id}/test")
    public Map<String, Object> test(@PathVariable long id) {
        return service.test(id);
    }

    /** 读取向量数据库连接配置。
     * 接口映射：GET /api/retrieval-models/vector-store。该入口将请求参数交给 service.vectorConfig() 处理。
     *
     * @return 返回本次操作生成的结果字段映射。
     */
    @GetMapping("/vector-store")
    public Map<String, Object> vectorConfig() {
        return service.vectorConfig();
    }

    /** 保存向量数据库连接配置。
     * 接口映射：PUT /api/retrieval-models/vector-store。该入口将请求参数交给 service.saveVectorConfig() 处理。
     *
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PutMapping("/vector-store")
    public Map<String, Object> saveVectorConfig(@RequestBody JsonNode body) {
        return service.saveVectorConfig(body);
    }

    /** 测试向量数据库连通性。
     * 接口映射：POST /api/retrieval-models/vector-store/test。该入口将请求参数交给 service.testVectorConfig() 处理。
     *
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping("/vector-store/test")
    public Map<String, Object> testVectorConfig() {
        return service.testVectorConfig();
    }
}
