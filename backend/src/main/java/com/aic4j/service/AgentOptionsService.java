package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;

/** 智能体短期记忆及语音配置。 */
public interface AgentOptionsService {
    /**
     * 读取智能体选项服务所需的数据并返回结果。
     * @param agentId 智能体标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> get(long agentId);

    /**
     * 创建或保存智能体选项服务操作，并返回操作结果。
     * @param agentId 智能体标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> save(long agentId, JsonNode body);

    /**
     * 创建或保存工作区，并返回操作结果。
     * @param agentId 智能体标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> saveWorkspace(long agentId, JsonNode body);
}
