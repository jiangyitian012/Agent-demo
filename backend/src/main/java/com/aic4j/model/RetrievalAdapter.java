package com.aic4j.model;

import com.aic4j.entity.RetrievalModel;
import java.util.List;
import java.util.Map;

/** 通过适配器隔离不同厂商的检索模型。 */
public interface RetrievalAdapter {
    String provider();

    List<List<Double>> embed(RetrievalModel model, String key, List<String> texts, boolean query);

    List<Map<String, Object>> rerank(
            RetrievalModel model, String key, String query, List<String> documents, int topN);
}
