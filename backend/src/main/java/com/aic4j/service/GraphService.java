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

    /** 外部调用使用隔离后的内部身份，同时保留原始用户标识供提示词变量使用。 */
    Map<String, Object> chatExternal(long agentId, String internalUserId, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId);

    Map<String, Object> startDebug(
            long agentId, String userId, String message, Map<String, String> memoryEntities);

    Map<String, Object> debugState(String runId);

    Map<String, Object> debugStep(String runId, String checkpointId);

    void stopDebug(String runId);

    List<Map<String, Object>> history(long agentId, String userKey, String sessionId);

    void clearHistory(long agentId, String userKey, String sessionId);
}
