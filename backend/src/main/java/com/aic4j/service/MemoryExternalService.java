package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

/** 对外记忆接口按智能体挂载、规则和实体限制访问。 */
public interface MemoryExternalService {
    Map<String, Object> add(
            long agentId, long libraryId, String key, JsonNode input, boolean async);

    Map<String, Object> event(
            long agentId, long libraryId, String eventId, JsonNode input, boolean retry);

    List<Map<String, Object>> search(long agentId, long libraryId, JsonNode input);

    void update(long agentId, long libraryId, long entryId, JsonNode input);

    void delete(long agentId, long libraryId, long entryId, JsonNode input);

    int forget(long agentId, long libraryId, JsonNode input);

    Map<String, Object> task(long agentId, long libraryId, long taskId, JsonNode input);
}
