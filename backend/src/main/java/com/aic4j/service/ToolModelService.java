package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

/** 多模态模型配置与统一调用。 */
public interface ToolModelService {
    List<Map<String, Object>> list();

    Map<String, Object> save(Long id, JsonNode body);

    void delete(long id);

    Map<String, Object> test(long id);

    Map<String, Object> asr(long id, byte[] audio, String filename);

    byte[] tts(long id, String text, String voice);

    String ocr(long id, byte[] file, String filename);

    void require(long id, String capability);
}
