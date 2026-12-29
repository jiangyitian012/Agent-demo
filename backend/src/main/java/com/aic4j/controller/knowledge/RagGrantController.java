package com.aic4j.controller.knowledge;

import com.aic4j.service.RagGrantService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 为第三方凭据独立管理知识原文与统计授权，租户由管理端登录态提供。 */
@RestController
@RequestMapping("/api/access-keys/{keyId}/rag")
public class RagGrantController {
    private final RagGrantService service;

    /** 注入凭据授权服务。 */
    public RagGrantController(RagGrantService service) { this.service = service; }

    /** 仅列出凭据当前绑定知识库可配置的已发布自动导入版本。 */
    @GetMapping
    public List<Map<String, Object>> list(@PathVariable long keyId) { return service.list(keyId); }

    /** 更新一条版本授权，两种权限必须显式指定，省略或传递非布尔值均拒绝。 */
    @PutMapping("/{versionId}")
    public void save(@PathVariable long keyId, @PathVariable long versionId, @RequestBody JsonNode body) {
        // 两种模式互斥，不能在授予少数列的同时继续开放全文。
        if (body.isObject() && body.size() == 1 && body.has("window")) {
            service.restrict(keyId, versionId, body.get("window"));
            return;
        }
        if (!body.path("allowText").isBoolean() || !body.path("allowStats").isBoolean() || body.size() != 2)
            throw new IllegalArgumentException("请明确指定全文与统计权限");
        service.save(keyId, versionId, body.path("allowText").booleanValue(), body.path("allowStats").booleanValue());
    }
}
