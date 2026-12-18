package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 执行会话图并查看检查点。 */
public interface GraphService {
    Map<String, Object> chat(long agentId, String userKey, String sessionId, String message);

    Map<String, Object> chat(
            long agentId,
            String userKey,
            String sessionId,
            String message,
            Map<String, String> memoryEntities);

    Map<String, Object> startDebug(
            long agentId, String userId, String message, Map<String, String> memoryEntities);

    Map<String, Object> debugState(String runId);

    Map<String, Object> debugStep(String runId, String checkpointId);

    void stopDebug(String runId);

    List<Map<String, Object>> history(long agentId, String userKey, String sessionId);

    void clearHistory(long agentId, String userKey, String sessionId);
}
