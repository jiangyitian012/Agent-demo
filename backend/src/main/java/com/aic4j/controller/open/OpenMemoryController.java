package com.aic4j.controller.open;

import com.aic4j.service.AccessKeyService;
import com.aic4j.service.MemoryExternalService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** 第三方通过智能体凭据访问已授权的记忆库。 */
@RestController
@RequestMapping("/api/open/v1/agents/{agentId}/memory-libraries/{libraryId}")
public class OpenMemoryController {
    private final AccessKeyService keys;
    private final MemoryExternalService memory;

    public OpenMemoryController(AccessKeyService keys, MemoryExternalService memory) {
        this.keys = keys;
        this.memory = memory;
    }

    /** 通过开放接口向指定用户的长期记忆写入内容。 */
    @PostMapping("/entries")
    public Map<String, Object> add(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody JsonNode input) {
        keys.authenticate(auth, agentId);
        return memory.add(agentId, libraryId, key, input, false);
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
        keys.authenticate(auth, agentId);
        return memory.add(agentId, libraryId, key, input, true);
    }

    /** 按智能体和用户标识读取长期记忆。 */
    @PostMapping("/entries/search")
    public Map<String, Object> search(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        keys.authenticate(auth, agentId);
        return Map.of("items", memory.search(agentId, libraryId, input));
    }

    /** 向长期记忆提交一条结构化事件。 */
    @PostMapping("/events/{eventId}/query")
    public Map<String, Object> event(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @PathVariable String eventId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        keys.authenticate(auth, agentId);
        return memory.event(agentId, libraryId, eventId, input, false);
    }

    /** 通过开放接口重试失败的记忆任务。 */
    @PostMapping("/events/{eventId}/retry")
    public Map<String, Object> retry(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @PathVariable String eventId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        keys.authenticate(auth, agentId);
        return memory.event(agentId, libraryId, eventId, input, true);
    }

    /** 通过开放接口更新用户的长期记忆。 */
    @PutMapping("/entries/{entryId}")
    public void update(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @PathVariable long entryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        keys.authenticate(auth, agentId);
        memory.update(agentId, libraryId, entryId, input);
    }

    /** 通过开放接口删除指定长期记忆。 */
    @DeleteMapping("/entries/{entryId}")
    public void delete(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @PathVariable long entryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        keys.authenticate(auth, agentId);
        memory.delete(agentId, libraryId, entryId, input);
    }

    /** 通过开放接口删除用户在指定记忆库中的长期记忆。 */
    @DeleteMapping("/subject-memories")
    public Map<String, Object> forget(
            @PathVariable long agentId,
            @PathVariable long libraryId,
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody JsonNode input) {
        keys.authenticate(auth, agentId);
        return Map.of("deletedCount", memory.forget(agentId, libraryId, input));
    }
}
