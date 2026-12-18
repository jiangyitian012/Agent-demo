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

    public AccessKeyController(AccessKeyService service) {
        this.service = service;
    }

    public record Input(String name, Long agentId, Long scopeKeyId) {}

    /** 分页前读取当前已创建的接入凭据。 */
    @GetMapping
    public List<Map<String, Object>> list() {
        return service.list();
    }

    /** 为指定智能体创建接入凭据，密钥只在创建响应中展示一次。 */
    @PostMapping
    public Map<String, Object> create(@RequestBody Input input) {
        if (input.agentId() == null) throw new IllegalArgumentException("请选择智能体");
        return service.create(input.name(), input.agentId(), input.scopeKeyId());
    }

    /** 撤销接入凭据，使其后续请求无法通过认证。 */
    @DeleteMapping("/{id}")
    public void revoke(@PathVariable long id) {
        service.revoke(id);
    }

    /** 更新令牌但保留接入方身份，避免轮换后无法读取已有记忆。 */
    @PostMapping("/{id}/rotate")
    public Map<String, Object> rotate(@PathVariable long id) { return service.rotate(id); }
}
