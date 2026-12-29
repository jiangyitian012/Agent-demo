package com.aic4j.controller.open;

import com.aic4j.service.UserTokenService;
import com.aic4j.service.MemoryExternalService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/**
 * 第三方使用用户令牌访问智能体已授权的记忆库。
 * 每个入口先认证令牌，再将请求中的外部实体转换成接入范围内的内部实体标识。
 */
@RestController
@RequestMapping("/api/open/v1/agents/{agentId}/memory-libraries/{libraryId}")
public class OpenMemoryController {
    private final UserTokenService tokens;
    private final MemoryExternalService memory;
    /**
     * 注入第三方用户令牌认证和外部记忆访问服务。
     * @param tokens 第三方用户令牌管理与认证服务。
     * @param memory 第三方长期记忆访问服务。
     */
    public OpenMemoryController(UserTokenService tokens, MemoryExternalService memory) {
        this.tokens = tokens;
        this.memory = memory;
    }

    /** 通过开放接口向指定用户的长期记忆写入内容。
     * 接口映射：POST /api/open/v1/agents/{agentId}/memory-libraries/{libraryId}/entries。
     *
     * @param agentId 智能体标识。
     * @param libraryId 已授权的记忆库标识
     * @param auth 绑定当前智能体和用户的 Bearer 用户令牌
     * @param key 防止重复写入的幂等键
     * @param input 包含实体、规则、类型和记忆内容的请求
     * @return 外部事件标识、处理状态及创建数量
     */
    @PostMapping("/entries")
    public Map<String, Object> add(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody JsonNode input) {
        UserTokenService.Identity identity = tokens.authenticate(auth, agentId);
        return memory.add(agentId, libraryId, key, scopedInput(identity, input), false);
    }

    /** 通过模型从用户提供的文本中提取记忆。
     * 接口映射：POST /api/open/v1/agents/{agentId}/memory-libraries/{libraryId}/entries/extract-async。
     *
     * @param agentId 智能体标识。
     * @param libraryId 已授权的记忆库标识
     * @param auth 绑定当前智能体和用户的 Bearer 用户令牌
     * @param key 防止重复提交的幂等键
     * @param input 包含实体和待提取文本等字段的请求
     * @return 已接收事件的标识与处理状态，HTTP 状态为 202
     */
    @PostMapping("/entries/extract-async")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, Object> extract(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody JsonNode input) {
        UserTokenService.Identity identity = tokens.authenticate(auth, agentId);
        return memory.add(agentId, libraryId, key, scopedInput(identity, input), true);
    }

    /** 按智能体和用户标识读取长期记忆。
     * 接口映射：POST /api/open/v1/agents/{agentId}/memory-libraries/{libraryId}/entries/search。
     *
     * @param agentId 智能体标识。
     * @param libraryId 已授权的记忆库标识
     * @param auth 绑定当前智能体和用户的 Bearer 用户令牌
     * @param input 实体和可选查询条件
     * @return items 字段中的授权记忆条目列表
     */
    @PostMapping("/entries/search")
    public Map<String, Object> search(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        UserTokenService.Identity identity = tokens.authenticate(auth, agentId);
        return Map.of("items", memory.search(agentId, libraryId, scopedInput(identity, input)));
    }

    /** 查询之前提交的外部记忆事件及其抽取任务汇总状态。
     * 接口映射：POST /api/open/v1/agents/{agentId}/memory-libraries/{libraryId}/events/{eventId}/query。
     *
     * @param agentId 智能体标识。
     * @param libraryId 已授权的记忆库标识
     * @param eventId 外部记忆事件标识
     * @param auth 绑定当前智能体和用户的 Bearer 用户令牌
     * @param input 当前用户的外部实体标识
     * @return 事件状态、创建条目数和时间
     */
    @PostMapping("/events/{eventId}/query")
    public Map<String, Object> event(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @PathVariable String eventId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        UserTokenService.Identity identity = tokens.authenticate(auth, agentId);
        return memory.event(agentId, libraryId, eventId, scopedInput(identity, input), false);
    }

    /** 查询对话触发的长期记忆抽取任务。
     * 接口映射：POST /api/open/v1/agents/{agentId}/memory-libraries/{libraryId}/tasks/{taskId}/query。
     *
     * @param agentId 智能体标识。
     * @param libraryId 已授权的记忆库标识
     * @param taskId 记忆抽取任务标识
     * @param auth 绑定当前智能体和用户的 Bearer 用户令牌
     * @param input 当前用户的外部实体标识
     * @return 任务状态、处理结果数量及错误信息
     */
    @PostMapping("/tasks/{taskId}/query")
    public Map<String, Object> task(@PathVariable long agentId, @PathVariable long libraryId,
            @PathVariable long taskId, @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        UserTokenService.Identity identity = tokens.authenticate(auth, agentId);
        return memory.task(agentId, libraryId, taskId, scopedInput(identity, input));
    }

    /** 通过开放接口重试失败的记忆任务。
     * 接口映射：POST /api/open/v1/agents/{agentId}/memory-libraries/{libraryId}/events/{eventId}/retry。
     *
     * @param agentId 智能体标识。
     * @param libraryId 已授权的记忆库标识
     * @param eventId 外部记忆事件标识
     * @param auth 绑定当前智能体和用户的 Bearer 用户令牌
     * @param input 当前用户的外部实体标识
     * @return 事件及其任务重新提交后的汇总状态
     */
    @PostMapping("/events/{eventId}/retry")
    public Map<String, Object> retry(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @PathVariable String eventId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        UserTokenService.Identity identity = tokens.authenticate(auth, agentId);
        return memory.event(agentId, libraryId, eventId, scopedInput(identity, input), true);
    }

    /** 通过开放接口更新用户的长期记忆。
     * 接口映射：PUT /api/open/v1/agents/{agentId}/memory-libraries/{libraryId}/entries/{entryId}。
     *
     * @param agentId 智能体标识。
     * @param libraryId 已授权的记忆库标识
     * @param entryId 待更新的记忆条目标识
     * @param auth 绑定当前智能体和用户的 Bearer 用户令牌
     * @param input 当前外部实体标识及更新内容
     */
    @PutMapping("/entries/{entryId}")
    public void update(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @PathVariable long entryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        UserTokenService.Identity identity = tokens.authenticate(auth, agentId);
        memory.update(agentId, libraryId, entryId, scopedInput(identity, input));
    }

    /** 通过开放接口删除指定长期记忆。
     * 接口映射：DELETE /api/open/v1/agents/{agentId}/memory-libraries/{libraryId}/entries/{entryId}。
     *
     * @param agentId 智能体标识。
     * @param libraryId 已授权的记忆库标识
     * @param entryId 待删除的记忆条目标识
     * @param auth 绑定当前智能体和用户的 Bearer 用户令牌
     * @param input 当前用户的外部实体标识
     */
    @DeleteMapping("/entries/{entryId}")
    public void delete(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @PathVariable long entryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        UserTokenService.Identity identity = tokens.authenticate(auth, agentId);
        memory.delete(agentId, libraryId, entryId, scopedInput(identity, input));
    }

    /** 通过开放接口删除用户在指定记忆库中的长期记忆。
     * 接口映射：DELETE /api/open/v1/agents/{agentId}/memory-libraries/{libraryId}/subject-memories。
     *
     * @param agentId 智能体标识。
     * @param libraryId 已授权的记忆库标识
     * @param auth 绑定当前智能体和用户的 Bearer 用户令牌
     * @param input 当前用户的外部实体标识
     * @return deletedCount 表示成功删除的条目数
     */
    @DeleteMapping("/subject-memories")
    public Map<String, Object> forget(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        UserTokenService.Identity identity = tokens.authenticate(auth, agentId);
        return Map.of("deletedCount", memory.forget(agentId, libraryId, scopedInput(identity, input)));
    }

    /**
     * 检查请求中的外部实体与已认证用户一致，再复制请求并替换成内部隔离实体标识。
     * 原始请求对象不被修改，后续服务只处理已限定接入范围的实体。
     *
     * @param identity 已认证的第三方用户身份
     * @param input 可包含外部 entityId 的请求对象
     * @return entityId 已替换为内部主体标识的请求副本
     */
    private JsonNode scopedInput(UserTokenService.Identity identity, JsonNode input) {
        if (input == null || !input.isObject()) throw new IllegalArgumentException("请求参数格式无效");
        JsonNode requested = input.get("entityId");
        if (requested != null && (!requested.isTextual() || !identity.externalId().equals(requested.asText())))
            throw new SecurityException("请求实体与用户令牌不一致");
        ObjectNode copy = ((ObjectNode) input).deepCopy();
        copy.put("entityId", identity.subjectId());
        return copy;
    }
}
