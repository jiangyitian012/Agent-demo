package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 管理模型配置并测试真实连接。 */
public interface ModelConfigService {
    record Input(String name, String provider, String model, String apiKey) {}

    List<Map<String, Object>> list();

    Map<String, Object> save(Long id, Input input);

    void delete(Long id);

    Map<String, Object> test(Long id);
}
