package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

/** 管理智能体可调用的工具，并校验第三方工具参数。 */
public interface AgentPluginService {
    List<Map<String, Object>> list(long agentId);
    Map<String, Object> save(long agentId, Long id, JsonNode body);
    void delete(long agentId, long id);
    Map<String, JsonNode> validateParameters(long agentId, JsonNode parameters);
    String run(long agentId, String provider, String model, String system, String input,
            Map<String, JsonNode> parameters);
    String run(long agentId, String provider, String model, String system, String input,
            Map<String, JsonNode> parameters, long skillRunId, boolean toolsConfirmed);
}
