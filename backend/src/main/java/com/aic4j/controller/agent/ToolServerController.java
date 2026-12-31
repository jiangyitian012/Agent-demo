package com.aic4j.controller.agent;

import com.aic4j.service.ToolServerService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 租户工具服务、智能体挂载与第三方授权接口。
 * 租户身份由控制台会话确定，接口没有可覆盖身份的 tenantId 字段。
 */
@RestController
@RequestMapping("/api")
public class ToolServerController {
    private final ToolServerService service;

    /** 服务变更采用上次读取到的修订号。 */
    public record Change(long revision, List<String> names) {}
    /** 只提交服务和远端工具的标识，地址和 Schema 均从服务端读取。 */
    public record Binding(long serverId, long revision, String name, String toolId) {}
    /** 使用挂载主键授权，不能将别名用作授权标识。 */
    public record Grant(String version, List<Long> pluginIds) {}

    /** 注入当前租户的工具管理服务。 */
    public ToolServerController(ToolServerService service) { this.service = service; }

    /** 读取服务清单，不回传明文和密文。 */
    @GetMapping("/tool-servers")
    public List<Map<String, Object>> list() { return service.list(); }

    /** 新服务默认无已启用工具，需审核后手动选择。 */
    @PostMapping("/tool-servers")
    public Map<String, Object> create(@RequestBody JsonNode input) { return service.save(null, input); }

    /** 更新服务配置。 */
    @PutMapping("/tool-servers/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody JsonNode input) {
        return service.save(id, input);
    }

    /** 检测 MCP 服务及其目录，不调用任何具体工具。 */
    @PostMapping("/tool-servers/{id}/probe")
    public Map<String, Object> discover(@PathVariable long id, @RequestBody Change input) {
        return service.discover(id, input.revision());
    }

    /** 提交本次勾选的工具名称，校验目录修订号。 */
    @PutMapping("/tool-servers/{id}/selection")
    public Map<String, Object> select(@PathVariable long id, @RequestBody Change input) {
        return service.select(id, input.revision(), input.names());
    }

    /** 删除前检查服务修订号和所有智能体引用。 */
    @DeleteMapping("/tool-servers/{id}")
    public void delete(@PathVariable long id, @RequestParam long revision) { service.delete(id, revision); }

    /** 以明确别名挂载一个已经过租户审核的工具。 */
    @PostMapping("/agents/{agentId}/tool-bindings")
    public Map<String, Object> bind(@PathVariable long agentId, @RequestBody Binding input) {
        return service.bind(agentId, input.serverId(), input.revision(), input.name(), input.toolId());
    }

    /** 只列出该凭据绑定的智能体工具。 */
    @GetMapping("/access-keys/{id}/tools")
    public Map<String, Object> grants(@PathVariable long id) { return service.grants(id); }

    /** 事务内校验并替换完整白名单。 */
    @PutMapping("/access-keys/{id}/tools")
    public Map<String, Object> grant(@PathVariable long id, @RequestBody Grant input) {
        return service.grant(id, input.version(), input.pluginIds());
    }
}
