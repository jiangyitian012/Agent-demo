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

    /**
     * 注入长期记忆管理和语义索引服务，由各管理接口委托处理。
     * @param service 长期记忆管理、召回与抽取任务服务。
     * @param semantic 长期记忆向量索引与相关性排序服务。
     */
    public MemoryLibraryController(
            MemoryManagementService service, MemorySemanticService semantic) {
        this.service = service;
        this.semantic = semantic;
    }

    /** 分页查询记忆库。
     * 接口映射：GET /api/memory-libraries。该入口将请求参数交给 service.libraries() 处理。
     *
     * @param page 页码，未提供时为 1
     * @param pageSize 每页条数，未提供时为 20
     * @return 记忆库列表、总数和分页信息
     */
    @GetMapping
    public Map<String, Object> libraries(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.libraries(page, pageSize);
    }

    /** 创建独立记忆库。
     * 接口映射：POST /api/memory-libraries。该入口将请求参数交给 service.saveLibrary() 处理。
     *
     * @param body 记忆库名称和描述
     * @return 新建记忆库的名称、描述和时间信息
     */
    @PostMapping
    public Map<String, Object> create(@RequestBody JsonNode body) {
        return service.saveLibrary(null, body);
    }

    /** 更新记忆库配置。
     * 接口映射：PUT /api/memory-libraries/{id}。该入口将请求参数交给 service.saveLibrary() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param body 记忆库名称和描述
     * @return 更新后的记忆库视图
     */
    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody JsonNode body) {
        return service.saveLibrary(id, body);
    }

    /** 删除指定记忆库。
     * 接口映射：DELETE /api/memory-libraries/{id}。该入口将请求参数交给 service.deleteLibrary() 处理。
     *
     * @param id 当前租户内的记忆库标识
     */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable long id) {
        service.deleteLibrary(id);
    }

    /** 读取记忆库中的记忆规则。
     * 接口映射：GET /api/memory-libraries/{id}/rules。该入口将请求参数交给 service.rules() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @return 记忆库中的事实、画像和技能等规则列表
     */
    @GetMapping("/{id}/rules")
    public List<Map<String, Object>> rules(@PathVariable long id) {
        return service.rules(id);
    }

    /** 读取记忆库的语义索引配置。
     * 接口映射：GET /api/memory-libraries/{id}/semantic。
     *
     * @param id 当前租户内的记忆库标识
     * @return 当前语义索引与检索模型配置
     */
    @GetMapping("/{id}/semantic")
    public Map<String, Object> semantic(@PathVariable long id) {
        return semantic.config(id);
    }

    /** 启用或更新记忆向量索引配置。
     * 接口映射：PUT /api/memory-libraries/{id}/semantic。
     *
     * @param id 当前租户内的记忆库标识
     * @param body 向量模型、可选重排序模型和启用状态
     * @return 保存后的语义索引和模型配置
     */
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

    /** 为记忆库新增记忆提取规则。
     * 接口映射：POST /api/memory-libraries/{id}/rules。该入口将请求参数交给 service.saveRule() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param body 规则名称、类型、提取配置和可选画像字段
     * @return 新建的记忆规则视图
     */
    @PostMapping("/{id}/rules")
    public Map<String, Object> addRule(@PathVariable long id, @RequestBody JsonNode body) {
        return service.saveRule(id, null, body);
    }

    /** 更新记忆库中的指定规则。
     * 接口映射：PUT /api/memory-libraries/{id}/rules/{ruleId}。该入口将请求参数交给 service.saveRule() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param ruleId 记忆规则标识
     * @param body 要更新的规则配置
     * @return 更新后的记忆规则视图
     */
    @PutMapping("/{id}/rules/{ruleId}")
    public Map<String, Object> updateRule(
            @PathVariable long id, @PathVariable long ruleId, @RequestBody JsonNode body) {
        return service.saveRule(id, ruleId, body);
    }

    /** 删除记忆库中的指定规则。
     * 接口映射：DELETE /api/memory-libraries/{id}/rules/{ruleId}。该入口将请求参数交给 service.deleteRule() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param ruleId 记忆规则标识
     */
    @DeleteMapping("/{id}/rules/{ruleId}")
    public void deleteRule(@PathVariable long id, @PathVariable long ruleId) {
        service.deleteRule(id, ruleId);
    }

    /** 按实体标识、内容或字段关键词及记忆类型筛选长期记忆条目。
     * 接口映射：POST /api/memory-libraries/{id}/entries/search。该入口将请求参数交给 service.entries() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param body 页码、实体 externalUserId、内容或字段关键词及记忆类型
     * @return 匹配实体、关键词或类型的记忆条目及分页信息
     */
    @PostMapping("/{id}/entries/search")
    public Map<String, Object> entries(@PathVariable long id, @RequestBody JsonNode body) {
        return service.entries(id, body);
    }

    /** 分页统计记忆库内各用户标识对应的长期记忆条目数。
     * 接口映射：GET /api/memory-libraries/{id}/subjects。该入口将请求参数交给 service.subjects() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param userId 可选的长期记忆实体标识筛选条件
     * @param page 页码，未提供时为 1
     * @param pageSize 每页条数，未提供时为 20
     * @return 实体标识、来源、记忆条数及分页信息
     */
    @GetMapping("/{id}/subjects")
    public Map<String, Object> subjects(
            @PathVariable long id,
            @RequestParam(defaultValue = "") String userId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.subjects(id, userId, page, pageSize);
    }

    /** 读取记忆条目的历史变更记录。
     * 接口映射：GET /api/memory-libraries/{id}/entries/{entryId}/history。该入口将请求参数交给 service.history() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param entryId 记忆条目标识
     * @return 条目的内容与事件字段变更历史
     */
    @GetMapping("/{id}/entries/{entryId}/history")
    public List<Map<String, Object>> history(@PathVariable long id, @PathVariable long entryId) {
        return service.history(id, entryId);
    }

    /** 查询与指定事件记忆相关的候选事件。
     * 接口映射：GET /api/memory-libraries/{id}/entries/{entryId}/event-candidates。该入口将请求参数交给 service.eventCandidates() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param entryId 记忆条目标识
     * @return 可供人工核对的候选事件列表
     */
    @GetMapping("/{id}/entries/{entryId}/event-candidates")
    public List<Map<String, Object>> eventCandidates(
            @PathVariable long id, @PathVariable long entryId) {
        return service.eventCandidates(id, entryId);
    }

    /** 确认待核实事件与目标记忆之间的关联。
     * 接口映射：POST /api/memory-libraries/{id}/entries/{entryId}/resolve-event。
     *
     * @param id 当前租户内的记忆库标识
     * @param entryId 记忆条目标识
     * @param body 包含正整数 targetEntryId 的请求
     */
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

    /** 人工更新长期记忆条目。
     * 接口映射：PUT /api/memory-libraries/{id}/entries/{entryId}。该入口将请求参数交给 service.updateEntry() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param entryId 记忆条目标识
     * @param body 人工修改后的记忆内容及允许调整的字段
     */
    @PutMapping("/{id}/entries/{entryId}")
    public void updateEntry(
            @PathVariable long id, @PathVariable long entryId, @RequestBody JsonNode body) {
        service.updateEntry(id, entryId, body);
    }

    /** 确认记忆条目，使其按当前规则生效。
     * 接口映射：PUT /api/memory-libraries/{id}/entries/{entryId}/confirm。该入口将请求参数交给 service.confirmEntry() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param entryId 记忆条目标识
     */
    @PutMapping("/{id}/entries/{entryId}/confirm")
    public void confirm(@PathVariable long id, @PathVariable long entryId) {
        service.confirmEntry(id, entryId);
    }

    /** 删除指定长期记忆条目。
     * 接口映射：DELETE /api/memory-libraries/{id}/entries/{entryId}。该入口将请求参数交给 service.deleteEntry() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param entryId 记忆条目标识
     */
    @DeleteMapping("/{id}/entries/{entryId}")
    public void deleteEntry(@PathVariable long id, @PathVariable long entryId) {
        service.deleteEntry(id, entryId);
    }

    /** 按用户标识删除该用户在记忆库中的长期记忆。
     * 接口映射：DELETE /api/memory-libraries/{id}/subject-memories。
     *
     * @param id 当前租户内的记忆库标识
     * @param body 包含要整体清除的实体标识 entityId 的请求
     * @return 包含已删除条数 deletedCount 的结果
     */
    @DeleteMapping("/{id}/subject-memories")
    public Map<String, Object> forget(@PathVariable long id, @RequestBody JsonNode body) {
        return Map.of("deletedCount", service.forgetSubject(id, body.path("entityId").asText("")));
    }

    /** 分页读取记忆写入、更新和删除审计记录。
     * 接口映射：GET /api/memory-libraries/{id}/audit。该入口将请求参数交给 service.audits() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param page 页码，未提供时为 1
     * @return 记忆审计记录及分页信息
     */
    @GetMapping("/{id}/audit")
    public Map<String, Object> audit(
            @PathVariable long id, @RequestParam(defaultValue = "1") int page) {
        return service.audits(id, page);
    }

    /** 分页读取后台记忆抽取任务。
     * 接口映射：GET /api/memory-libraries/{id}/tasks。该入口将请求参数交给 service.tasks() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param page 页码，未提供时为 1
     * @return 记忆抽取任务列表及分页信息
     */
    @GetMapping("/{id}/tasks")
    public Map<String, Object> tasks(
            @PathVariable long id, @RequestParam(defaultValue = "1") int page) {
        return service.tasks(id, page);
    }

    /** 读取单个抽取任务的处理状态，不返回用户原话。
     * 接口映射：GET /api/memory-libraries/{id}/tasks/{taskId}。该入口将请求参数交给 service.task() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param taskId 记忆抽取任务标识
     * @return 单个抽取任务的状态、次数和有效期
     */
    @GetMapping("/{id}/tasks/{taskId}")
    public Map<String, Object> task(@PathVariable long id, @PathVariable long taskId) {
        return service.task(id, taskId);
    }

    /** 重新处理失败的记忆抽取任务。
     * 接口映射：POST /api/memory-libraries/{id}/tasks/{taskId}/retry。该入口将请求参数交给 service.retryTask() 处理。
     *
     * @param id 当前租户内的记忆库标识
     * @param taskId 记忆抽取任务标识
     */
    @PostMapping("/{id}/tasks/{taskId}/retry")
    public void retry(@PathVariable long id, @PathVariable long taskId) {
        service.retryTask(id, taskId);
    }

    /** 读取智能体绑定的记忆库及用户标识配置。
     * 接口映射：GET /api/memory-libraries/agents/{agentId}/mounts。该入口将请求参数交给 service.mounts() 处理。
     *
     * @param agentId 所属智能体标识
     * @return 智能体挂载的记忆库、规则和实体字段配置
     */
    @GetMapping("/agents/{agentId}/mounts")
    public List<Map<String, Object>> mounts(@PathVariable long agentId) {
        return service.mounts(agentId);
    }

    /** 为智能体绑定记忆库并保存访问与实体标识配置。
     * 接口映射：PUT /api/memory-libraries/agents/{agentId}/mounts/{id}。该入口将请求参数交给 service.saveMount() 处理。
     *
     * @param agentId 所属智能体标识
     * @param id 当前租户内的记忆库标识
     * @param body 访问权限、规则标识以及实体标识来源等挂载配置
     */
    @PutMapping("/agents/{agentId}/mounts/{id}")
    public void mount(
            @PathVariable long agentId, @PathVariable long id, @RequestBody JsonNode body) {
        service.saveMount(agentId, id, body);
    }

    /** 解除智能体与记忆库之间的绑定。
     * 接口映射：DELETE /api/memory-libraries/agents/{agentId}/mounts/{id}。该入口将请求参数交给 service.deleteMount() 处理。
     *
     * @param agentId 所属智能体标识
     * @param id 当前租户内的记忆库标识
     */
    @DeleteMapping("/agents/{agentId}/mounts/{id}")
    public void unmount(@PathVariable long agentId, @PathVariable long id) {
        service.deleteMount(agentId, id);
    }
}
