package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 模型调用服务。 */
public interface ModelService {
    String chat(String provider, String model, String system, String message);

    /** 以原生 user / assistant 角色发送多轮上下文。 */
    String chatMessages(String provider, String model, String system, List<Map<String, String>> messages);

    /** 将真实模型返回的增量交给当前调用上下文。 */
    String streamMessages(String provider, String model, String system, List<Map<String, String>> messages);

    Map<String, Object> toolStep(String provider, String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools);

    String test(String provider, String model, String apiKey);

    List<Map<String, Object>> providers();
}
