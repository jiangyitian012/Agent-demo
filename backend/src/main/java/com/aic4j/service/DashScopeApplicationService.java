package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.List;
import java.util.function.Consumer;

/** 百炼应用调用协议；对外认证、会话和记忆绑定由服务端统一处理。 */
public interface DashScopeApplicationService {
    /**
     * 模型调用上下文。
     */
    record Invocation(long tenantId, long agentId, String sessionId, String sessionUserId,
            String displayUserId, String prompt, Map<String, String> libraryEntities,
            Map<String, String> promptVariables, Map<Long, List<List<String>>> knowledgeTagGroups,
            Map<String, JsonNode> pluginParameters, List<String> fileUrls, List<String> imageSources,
            String modelId, boolean incrementalOutput,
            Boolean enableThinking, boolean hasThoughts, String requestId, long accessKeyId,
            boolean confirmTools, List<String> confirmedToolIds, GraphTurn.Decision decision) {}
    /**
     * 模型调用结果对象。
     */
    record Result(String text, Map<String, Object> usage, String finishReason, Object thoughts, Object confirmation) {}

    /**
     * 执行Dash范围应用服务操作处理并返回相应结果。
     * @param appId 百炼应用标识。
     * @param authorization 调用方身份凭证。
     * @param workspace 百炼工作空间标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次处理得到的Dash范围应用服务操作对象或结果。
     */
    Invocation prepare(String appId, String authorization, String workspace, JsonNode body);
    /**
     * 执行当前操作并返回处理结果。
     * @param invocation 本次处理使用的invocation对象。
     * @param chunks 分片文本值。
     * @param thoughtChunks 思考过程分片文本值。
     * @return 返回本次处理得到的Dash范围应用服务操作对象或结果。
     */
    Result execute(Invocation invocation, Consumer<String> chunks, Consumer<String> thoughtChunks);
}
