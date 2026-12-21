package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.List;
import java.util.function.Consumer;

/** 百炼应用调用协议；对外认证、会话和记忆绑定由服务端统一处理。 */
public interface DashScopeApplicationService {
    record Invocation(long tenantId, long agentId, String sessionId, String sessionUserId,
            String displayUserId, String prompt, Map<String, String> libraryEntities,
            Map<String, String> promptVariables, Map<Long, List<List<String>>> knowledgeTagGroups,
            Map<String, JsonNode> pluginParameters, List<String> fileUrls, List<String> imageSources,
            String modelId, boolean incrementalOutput,
            Boolean enableThinking, boolean hasThoughts, String requestId, long accessKeyId) {}
    record Result(String text, Map<String, Object> usage, String finishReason, Object thoughts) {}

    Invocation prepare(String appId, String authorization, String workspace, JsonNode body);
    Result execute(Invocation invocation, Consumer<String> chunks, Consumer<String> thoughtChunks);
}
