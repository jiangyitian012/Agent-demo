package com.aic4j.controller.open;

import com.aic4j.service.SkillService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 管理指定第三方接入凭据可以调用的技能。 */
@RestController
@RequestMapping("/api/access-keys/{accessKeyId}/skills")
public class AccessSkillScopeController {
    private final SkillService service;
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param service 技能、版本、资源和授权管理服务。
     */
    public AccessSkillScopeController(SkillService service) { this.service = service; }
    /**
     * 查询当前组件管理的数据列表。
     * 接口映射：GET /api/access-keys/{accessKeyId}/skills。该入口将请求参数交给 service.accessSkills() 处理。
     *
     * @param accessKeyId 第三方接入密钥标识。
     * @return 返回符合当前查询条件的记录列表。
     */
    @GetMapping public List<Map<String, Object>> list(@PathVariable long accessKeyId) { return service.accessSkills(accessKeyId); }
    /**
     * 更新访问技能范围控制器操作并返回处理结果。
     * 接口映射：PUT /api/access-keys/{accessKeyId}/skills。该入口将请求参数交给 service.setAccessSkills() 处理。
     *
     * @param accessKeyId 第三方接入密钥标识。
     * @param body 当前请求 JSON 数据。
     */
    @PutMapping public void update(@PathVariable long accessKeyId, @RequestBody JsonNode body) { service.setAccessSkills(accessKeyId, body); }
}
