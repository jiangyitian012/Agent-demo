package com.aic4j.service;

import com.aic4j.entity.RetrievalModel;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

/** 检索模型、向量存储配置及实际调用。 */
public interface RetrievalModelService {
    List<Map<String, Object>> list();

    Map<String, Object> save(Long id, JsonNode body);

    void delete(long id);

    Map<String, Object> test(long id);

    RetrievalModel require(long id, String type);

    List<List<Double>> embed(long id, List<String> texts, boolean query);

    List<Map<String, Object>> rerank(long id, String query, List<String> documents, int topN);

    Map<String, Object> vectorConfig();

    Map<String, Object> saveVectorConfig(JsonNode body);

    Map<String, Object> testVectorConfig();

    JsonNode vectorRequest(String path, Object body);
}
