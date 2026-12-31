package com.aic4j.model;

import com.aic4j.entity.RetrievalModel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 兼容向量与重排序适配器，供知识分片、检索查询、长期记忆共同使用。
 * <p>
 * 只接受候选序号和有限数值。排序服务返回的文档正文永远不替换原始分片，
 * 防止返回结果带入当前租户与访问范围之外的证据。
 */
public final class CompatibleRetrievalAdapter implements RetrievalAdapter {
    private final ProviderCatalog.Provider vendor;
    private final ObjectMapper json;

    /** 实例只保存公开的厂商协议和序列化器。 */
    public CompatibleRetrievalAdapter(String provider, ObjectMapper json) {
        this.vendor = ProviderCatalog.require(provider);
        this.json = json;
    }

    /** 返回服务端统一后的编码。 */
    public String provider() { return vendor.code(); }

    /** 允许填写版本根路径或完整的操作路径，避免重复拼接。 */
    private String endpoint(String base, String suffix) {
        return base.endsWith(suffix) ? base : base + suffix;
    }

    /**
     * 批量计算向量。部分模型只输出原生维度，这类请求不强制发送 dimensions 字段。
     * @param model 租户已启用的检索模型
     * @param key 临时解密的密钥
     * @param texts 顺序与原始分片一致的文本
     * @param query 区分查询与文档编码
     * @return 还原为输入顺序的向量序列
     */
    public List<List<Double>> embed(RetrievalModel model, String key, List<String> texts, boolean query) {
        if (texts == null || texts.isEmpty() || texts.size() > 256) throw new IllegalArgumentException("向量批次大小无效");
        JsonNode body;
        if (vendor.gateway()) {
            body = GatewayAdapter.invoke(json, model.baseUrl, model.id, model.model, "embedding.create", key, 60,
                    Map.of("texts", texts, "dimensions", model.dimension, "textType", query ? "query" : "document"), 0);
        } else {
            Map<String, Object> input = new LinkedHashMap<String, Object>();
            input.put("model", model.model);
            input.put("input", texts);
            if (("OPENAI".equals(provider()) && model.model.startsWith("text-embedding-3"))
                    || ("GLM".equals(provider()) && model.model.startsWith("embedding-3"))
                    || "GOOGLE_GEMINI".equals(provider())) input.put("dimensions", model.dimension);
            body = ModelHttp.post(json, endpoint(model.baseUrl, "/embeddings"), key, input, 60, Map.of());
        }
        return vectors(body, texts.size(), model.dimension);
    }

    /** 每个输入恰好对应一条向量。索引重复、维度不符或非数字都会中止整批写入。 */
    static List<List<Double>> vectors(JsonNode body, int count, int dimension) {
        JsonNode items = body;
        for (String name : List.of("data", "embeddings", "vectors"))
            if (body.has(name)) { items = body.path(name); break; }
        if (!items.isArray() || items.size() != count) throw new IllegalStateException("返回向量数量不匹配");
        List<List<Double>> result = new ArrayList<List<Double>>(Collections.nCopies(count, null));
        for (int position = 0; position < count; position++) {
            JsonNode item = items.get(position);
            int index = item.has("index") ? indexOf(item, count) : position;
            if (result.get(index) != null) throw new IllegalStateException("返回向量位置重复");
            JsonNode data = item.isArray() ? item : item.path("embedding");
            if (!data.isArray() || data.size() != dimension) throw new IllegalStateException("向量维度与模型配置不一致");
            List<Double> values = new ArrayList<Double>(dimension);
            for (JsonNode cell : data) values.add(finite(cell));
            result.set(index, values);
        }
        return result;
    }

    /**
     * 对已有候选排序，不允许服务商扩大候选集合或用重复结果挤占名额。
     * @param documents 经本地权限校验后的原始候选
     * @param topN 最多保留的条数
     * @return 候选下标与相关性评分
     */
    public List<Map<String, Object>> rerank(RetrievalModel model, String key, String query,
            List<String> documents, int topN) {
        if (documents == null || documents.isEmpty() || topN <= 0) throw new IllegalArgumentException("排序候选或条数无效");
        int limit = Math.min(topN, documents.size());
        Map<String, Object> input = Map.of("model", model.model, "query", query, "documents", documents, "top_n", limit);
        JsonNode body = ModelHttp.post(json, endpoint(model.baseUrl, "/rerank"), key, input, 60, Map.of());
        JsonNode items = body.path("results");
        if (!items.isArray() || items.isEmpty() || items.size() > limit)
            throw new IllegalStateException("返回的重排序数量不匹配");
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        Set<Integer> seen = new HashSet<Integer>();
        for (JsonNode item : items) {
            int index = indexOf(item, documents.size());
            if (!seen.add(index)) throw new IllegalStateException("重排序返回重复编号");
            JsonNode score = item.has("relevance_score") ? item.path("relevance_score") : item.path("score");
            result.add(Map.of("index", index, "score", finite(score)));
        }
        return result;
    }

    /** 禁止把字符串、浮点数和超大整数截断后当作本地序号使用。 */
    private static int indexOf(JsonNode item, int count) {
        JsonNode cell = item.path("index");
        if (!cell.isIntegralNumber() || !cell.canConvertToInt() || cell.intValue() < 0 || cell.intValue() >= count)
            throw new IllegalStateException("检索结果序号无效");
        return cell.intValue();
    }

    /** 避免非有限值写入向量索引或参与相关性比较。 */
    private static double finite(JsonNode value) {
        if (!value.isNumber() || !Double.isFinite(value.doubleValue()))
            throw new IllegalStateException("检索服务返回了无效的数值");
        return value.doubleValue();
    }
}
