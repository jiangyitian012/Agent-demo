package com.aic4j.controller.access;

import com.aic4j.service.AccessKeyService;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 本机控制台的接入凭据管理接口。 */
@RestController
@RequestMapping("/api/access-keys")
public class AccessKeyController {
    private final AccessKeyService service;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 第三方接入凭据管理服务。
     */
    public AccessKeyController(AccessKeyService service) {
        this.service = service;
    }

    /**
     * 接口请求输入对象。
     */
    public record Input(String name, Long agentId, Long scopeKeyId) {}

    /** 分页前读取当前已创建的接入凭据。
     * 接口映射：GET /api/access-keys。该入口将请求参数交给 service.list() 处理。
     *
     * @return 返回符合当前查询条件的记录列表。
     */
    @GetMapping
    public List<Map<String, Object>> list() {
        return service.list();
    }

    /** 为指定智能体创建接入凭据，密钥只在创建响应中展示一次。
     * 接口映射：POST /api/access-keys。
     *
     * @param input 当前请求输入。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping
    public Map<String, Object> create(@RequestBody Input input) {
        if (input.agentId() == null) throw new IllegalArgumentException("请选择智能体");
        return service.create(input.name(), input.agentId(), input.scopeKeyId());
    }

    /** 撤销接入凭据，使其后续请求无法通过认证。
     * 接口映射：DELETE /api/access-keys/{id}。该入口将请求参数交给 service.revoke() 处理。
     *
     * @param id 记录标识。
     */
    @DeleteMapping("/{id}")
    public void revoke(@PathVariable long id) {
        service.revoke(id);
    }

    /** 更新令牌但保留接入方身份，避免轮换后无法读取已有记忆。
     * 接口映射：POST /api/access-keys/{id}/rotate。该入口将请求参数交给 service.rotate() 处理。
     *
     * @param id 记录标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping("/{id}/rotate")
    public Map<String, Object> rotate(@PathVariable long id) { return service.rotate(id); }
}
