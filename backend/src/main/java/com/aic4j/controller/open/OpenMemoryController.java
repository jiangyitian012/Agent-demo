package com.aic4j.controller.open;

import com.aic4j.service.AccessKeyService;
import com.aic4j.service.MemoryExternalService;
import com.aic4j.service.ExternalSubjectService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** 第三方通过智能体凭据访问已授权的记忆库。 */
@RestController
@RequestMapping("/api/open/v1/agents/{agentId}/memory-libraries/{libraryId}")
public class OpenMemoryController {
    private final AccessKeyService keys;
    private final MemoryExternalService memory;
    private final ExternalSubjectService subjects;

    public OpenMemoryController(AccessKeyService keys, MemoryExternalService memory, ExternalSubjectService subjects) {
        this.keys = keys;
        this.memory = memory;
        this.subjects = subjects;
    }

    /** 通过开放接口向指定用户的长期记忆写入内容。 */
    @PostMapping("/entries")
    public Map<String, Object> add(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody JsonNode input) {
        long scope = keys.authenticate(auth, agentId);
        return memory.add(agentId, libraryId, key, scopedInput(scope, input), false);
    }

    /** 通过模型从用户提供的文本中提取记忆。 */
    @PostMapping("/entries/extract-async")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, Object> extract(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody JsonNode input) {
        long scope = keys.authenticate(auth, agentId);
        return memory.add(agentId, libraryId, key, scopedInput(scope, input), true);
    }

    /** 按智能体和用户标识读取长期记忆。 */
    @PostMapping("/entries/search")
    public Map<String, Object> search(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        long scope = keys.authenticate(auth, agentId);
        return Map.of("items", memory.search(agentId, libraryId, scopedInput(scope, input)));
    }

    /** 向长期记忆提交一条结构化事件。 */
    @PostMapping("/events/{eventId}/query")
    public Map<String, Object> event(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @PathVariable String eventId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        long scope = keys.authenticate(auth, agentId);
        return memory.event(agentId, libraryId, eventId, scopedInput(scope, input), false);
    }

    /** 查询对话触发的长期记忆抽取任务。 */
    @PostMapping("/tasks/{taskId}/query")
    public Map<String, Object> task(@PathVariable long agentId, @PathVariable long libraryId,
            @PathVariable long taskId, @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        long scope = keys.authenticate(auth, agentId);
        return memory.task(agentId, libraryId, taskId, scopedInput(scope, input));
    }

    /** 通过开放接口重试失败的记忆任务。 */
    @PostMapping("/events/{eventId}/retry")
    public Map<String, Object> retry(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @PathVariable String eventId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        long scope = keys.authenticate(auth, agentId);
        return memory.event(agentId, libraryId, eventId, scopedInput(scope, input), true);
    }

    /** 通过开放接口更新用户的长期记忆。 */
    @PutMapping("/entries/{entryId}")
    public void update(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @PathVariable long entryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        long scope = keys.authenticate(auth, agentId);
        memory.update(agentId, libraryId, entryId, scopedInput(scope, input));
    }

    /** 通过开放接口删除指定长期记忆。 */
    @DeleteMapping("/entries/{entryId}")
    public void delete(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @PathVariable long entryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        long scope = keys.authenticate(auth, agentId);
        memory.delete(agentId, libraryId, entryId, scopedInput(scope, input));
    }

    /** 通过开放接口删除用户在指定记忆库中的长期记忆。 */
    @DeleteMapping("/subject-memories")
    public Map<String, Object> forget(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        long scope = keys.authenticate(auth, agentId);
        return Map.of("deletedCount", memory.forget(agentId, libraryId, scopedInput(scope, input)));
    }

    /** 同一接入方在对话和记忆接口中使用同一实体映射。 */
    private JsonNode scopedInput(long scope, JsonNode input) {
        if (input == null || !input.isObject() || !input.path("entityId").isTextual())
            throw new IllegalArgumentException("请提供实体 ID");
        ObjectNode copy = ((ObjectNode) input).deepCopy();
        copy.put("entityId", subjects.scoped(scope, input.path("entityId").asText()));
        return copy;
    }
}
