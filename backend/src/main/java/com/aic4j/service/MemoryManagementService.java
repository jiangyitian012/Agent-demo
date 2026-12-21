package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 记忆库、规则、条目和任务的服务接口。 */
public interface MemoryManagementService {
    Map<String, Object> libraries(int page, int pageSize);

    Map<String, Object> saveLibrary(Long id, JsonNode body);

    void deleteLibrary(long id);

    List<Map<String, Object>> rules(long libraryId);

    Map<String, Object> saveRule(long libraryId, Long ruleId, JsonNode body);

    void deleteRule(long libraryId, long ruleId);

    Map<String, Object> entries(long libraryId, JsonNode body);

    Map<String, Object> subjects(long libraryId, String userId, int page, int pageSize);

    List<Map<String, Object>> history(long libraryId, long entryId);

    List<Map<String, Object>> eventCandidates(long libraryId, long entryId);

    void resolveEvent(long libraryId, long entryId, long targetEntryId);

    void updateEntry(long libraryId, long entryId, JsonNode body);

    void confirmEntry(long libraryId, long entryId);

    void deleteEntry(long libraryId, long entryId);

    int forgetSubject(long libraryId, String userKey);

    Map<String, Object> audits(long libraryId, int page);

    Map<String, Object> tasks(long libraryId, int page);

    Map<String, Object> task(long libraryId, long taskId);

    void retryTask(long libraryId, long taskId);

    List<Map<String, Object>> mounts(long agentId);

    void saveMount(long agentId, long libraryId, JsonNode body);

    void deleteMount(long agentId, long libraryId);

    List<Map<String, Object>> enqueue(
            long agentId,
            String userKey,
            String sessionId,
            String message,
            Map<String, String> memoryEntities,
            List<String> previousUserMessages);

    int addExternal(
            long agentId,
            long libraryId,
            String entityId,
            long ruleId,
            String sourceId,
            JsonNode input);

    void enqueueExternal(
            long agentId,
            long libraryId,
            String entityId,
            List<Long> ruleIds,
            String sourceId,
            String message);

    int forgetExternal(long libraryId, String entityId, Set<Long> allowedRules);

    List<String> recall(
            long agentId, String userKey, Map<String, String> memoryEntities, String query);

    Map<String, Object> recallForDebug(
            long agentId, String userKey, Map<String, String> memoryEntities, String query);
}
