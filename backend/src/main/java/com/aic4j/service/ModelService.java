package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 模型调用服务。 */
public interface ModelService {
    String chat(String provider, String model, String system, String message);

    String test(String provider, String model, String apiKey);

    List<Map<String, Object>> providers();
}
