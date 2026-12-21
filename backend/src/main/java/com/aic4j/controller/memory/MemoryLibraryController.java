package com.aic4j.controller.memory;

import com.aic4j.service.MemoryManagementService;
import com.aic4j.service.MemorySemanticService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 独立记忆库管理接口。 */
@RestController
@RequestMapping("/api/memory-libraries")
public class MemoryLibraryController {
    private final MemoryManagementService service;
    private final MemorySemanticService semantic;

    public MemoryLibraryController(
            MemoryManagementService service, MemorySemanticService semantic) {
        this.service = service;
        this.semantic = semantic;
    }

    /** 分页查询记忆库。 */
    @GetMapping
    public Map<String, Object> libraries(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.libraries(page, pageSize);
    }

    /** 创建独立记忆库。 */
    @PostMapping
    public Map<String, Object> create(@RequestBody JsonNode body) {
        return service.saveLibrary(null, body);
    }

    /** 更新记忆库配置。 */
    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody JsonNode body) {
        return service.saveLibrary(id, body);
    }

    /** 删除指定记忆库。 */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable long id) {
        service.deleteLibrary(id);
    }

    /** 读取记忆库中的记忆规则。 */
    @GetMapping("/{id}/rules")
    public List<Map<String, Object>> rules(@PathVariable long id) {
        return service.rules(id);
    }

    /** 读取记忆库的语义索引配置。 */
    @GetMapping("/{id}/semantic")
    public Map<String, Object> semantic(@PathVariable long id) {
        return semantic.config(id);
    }

    /** 启用或更新记忆向量索引配置。 */
    @PutMapping("/{id}/semantic")
    public Map<String, Object> saveSemantic(@PathVariable long id, @RequestBody JsonNode body) {
        Long modelId =
                body.path("embeddingModelId").isNumber()
                        ? body.path("embeddingModelId").asLong()
                        : null;
        if (body.has("rerankModelId")) {
            Long rerankId = body.path("rerankModelId").isNumber() ? body.path("rerankModelId").asLong() : null;
            semantic.saveConfig(id, modelId, rerankId, body.path("enabled").asBoolean(false));
        } else semantic.saveConfig(id, modelId, body.path("enabled").asBoolean(false));
        return semantic.config(id);
    }

    /** 为记忆库新增记忆提取规则。 */
    @PostMapping("/{id}/rules")
    public Map<String, Object> addRule(@PathVariable long id, @RequestBody JsonNode body) {
        return service.saveRule(id, null, body);
    }

    /** 更新记忆库中的指定规则。 */
    @PutMapping("/{id}/rules/{ruleId}")
    public Map<String, Object> updateRule(
            @PathVariable long id, @PathVariable long ruleId, @RequestBody JsonNode body) {
        return service.saveRule(id, ruleId, body);
    }

    /** 删除记忆库中的指定规则。 */
    @DeleteMapping("/{id}/rules/{ruleId}")
    public void deleteRule(@PathVariable long id, @PathVariable long ruleId) {
        service.deleteRule(id, ruleId);
    }

    /** 按用户标识、规则和状态筛选长期记忆条目。 */
    @PostMapping("/{id}/entries/search")
    public Map<String, Object> entries(@PathVariable long id, @RequestBody JsonNode body) {
        return service.entries(id, body);
    }

    /** 分页统计记忆库内各用户标识对应的长期记忆条目数。 */
    @GetMapping("/{id}/subjects")
    public Map<String, Object> subjects(
            @PathVariable long id,
            @RequestParam(defaultValue = "") String userId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.subjects(id, userId, page, pageSize);
    }

    /** 读取记忆条目的历史变更记录。 */
    @GetMapping("/{id}/entries/{entryId}/history")
    public List<Map<String, Object>> history(@PathVariable long id, @PathVariable long entryId) {
        return service.history(id, entryId);
    }

    /** 查询与指定事件记忆相关的候选事件。 */
    @GetMapping("/{id}/entries/{entryId}/event-candidates")
    public List<Map<String, Object>> eventCandidates(
            @PathVariable long id, @PathVariable long entryId) {
        return service.eventCandidates(id, entryId);
    }

    /** 确认待核实事件与目标记忆之间的关联。 */
    @PostMapping("/{id}/entries/{entryId}/resolve-event")
    public void resolveEvent(
            @PathVariable long id, @PathVariable long entryId, @RequestBody JsonNode body) {
        try {
            String value = body.path("targetEntryId").asText("");
            if (!value.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
            service.resolveEvent(id, entryId, Long.parseLong(value));
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("请选择有效的目标事件");
        }
    }

    /** 人工更新长期记忆条目。 */
    @PutMapping("/{id}/entries/{entryId}")
    public void updateEntry(
            @PathVariable long id, @PathVariable long entryId, @RequestBody JsonNode body) {
        service.updateEntry(id, entryId, body);
    }

    /** 确认记忆条目，使其按当前规则生效。 */
    @PutMapping("/{id}/entries/{entryId}/confirm")
    public void confirm(@PathVariable long id, @PathVariable long entryId) {
        service.confirmEntry(id, entryId);
    }

    /** 删除指定长期记忆条目。 */
    @DeleteMapping("/{id}/entries/{entryId}")
    public void deleteEntry(@PathVariable long id, @PathVariable long entryId) {
        service.deleteEntry(id, entryId);
    }

    /** 按用户标识删除该用户在记忆库中的长期记忆。 */
    @DeleteMapping("/{id}/subject-memories")
    public Map<String, Object> forget(@PathVariable long id, @RequestBody JsonNode body) {
        return Map.of("deletedCount", service.forgetSubject(id, body.path("entityId").asText("")));
    }

    /** 分页读取记忆写入、更新和删除审计记录。 */
    @GetMapping("/{id}/audit")
    public Map<String, Object> audit(
            @PathVariable long id, @RequestParam(defaultValue = "1") int page) {
        return service.audits(id, page);
    }

    /** 分页读取后台记忆抽取任务。 */
    @GetMapping("/{id}/tasks")
    public Map<String, Object> tasks(
            @PathVariable long id, @RequestParam(defaultValue = "1") int page) {
        return service.tasks(id, page);
    }

    /** 读取单个抽取任务的处理状态，不返回用户原话。 */
    @GetMapping("/{id}/tasks/{taskId}")
    public Map<String, Object> task(@PathVariable long id, @PathVariable long taskId) {
        return service.task(id, taskId);
    }

    /** 重新处理失败的记忆抽取任务。 */
    @PostMapping("/{id}/tasks/{taskId}/retry")
    public void retry(@PathVariable long id, @PathVariable long taskId) {
        service.retryTask(id, taskId);
    }

    /** 读取智能体绑定的记忆库及用户标识配置。 */
    @GetMapping("/agents/{agentId}/mounts")
    public List<Map<String, Object>> mounts(@PathVariable long agentId) {
        return service.mounts(agentId);
    }

    /** 为智能体绑定记忆库并保存访问与实体标识配置。 */
    @PutMapping("/agents/{agentId}/mounts/{id}")
    public void mount(
            @PathVariable long agentId, @PathVariable long id, @RequestBody JsonNode body) {
        service.saveMount(agentId, id, body);
    }

    /** 解除智能体与记忆库之间的绑定。 */
    @DeleteMapping("/agents/{agentId}/mounts/{id}")
    public void unmount(@PathVariable long agentId, @PathVariable long id) {
        service.deleteMount(agentId, id);
    }
}
