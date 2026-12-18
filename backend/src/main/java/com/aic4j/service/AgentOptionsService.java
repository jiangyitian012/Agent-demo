package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;

/** 智能体短期记忆及语音配置。 */
public interface AgentOptionsService {
    Map<String, Object> get(long agentId);

    Map<String, Object> save(long agentId, JsonNode body);

    Map<String, Object> saveWorkspace(long agentId, JsonNode body);
}
