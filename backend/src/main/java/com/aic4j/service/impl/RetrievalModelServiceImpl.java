package com.aic4j.service.impl;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.model.RetrievalAdapter;
import com.aic4j.security.SecretCipher;
import com.aic4j.security.TenantContext;
import com.aic4j.service.RetrievalModelService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** 检索模型密钥和向量存储凭据均加密保存。 */
@Service
public class RetrievalModelServiceImpl implements RetrievalModelService {
    private final RetrievalModelMapper models;
    private final VectorConfigMapper vectors;
    private final KnowledgeSettingsMapper knowledge;
    private final MemorySemanticConfigMapper memoryConfigs;
    private final SecretCipher cipher;
    private final ObjectMapper json;
    private final List<RetrievalAdapter> adapters;
    @Value("${app.security.allowed-retrieval-hosts:dashscope.aliyuncs.com:443,dashscope-intl.aliyuncs.com:443,dashscope-us.aliyuncs.com:443}")
    private String allowedRetrievalHosts = "dashscope.aliyuncs.com:443,dashscope-intl.aliyuncs.com:443,dashscope-us.aliyuncs.com:443";
    @Value("${app.security.allowed-vector-hosts:127.0.0.1:19530,localhost:19530}")
    private String allowedVectorHosts = "127.0.0.1:19530,localhost:19530";
    private final HttpClient client =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public RetrievalModelServiceImpl(
            RetrievalModelMapper models,
            VectorConfigMapper vectors,
            KnowledgeSettingsMapper knowledge,
            MemorySemanticConfigMapper memoryConfigs,
            SecretCipher cipher,
            ObjectMapper json,
            List<RetrievalAdapter> adapters) {
        this.models = models;
        this.vectors = vectors;
        this.knowledge = knowledge;
        this.memoryConfigs = memoryConfigs;
        this.cipher = cipher;
        this.json = json;
        this.adapters = adapters;
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (RetrievalModel item :
                models.selectList(new QueryWrapper<RetrievalModel>().orderByDesc("id")))
            result.add(view(item));
        return result;
    }

    public Map<String, Object> save(Long id, JsonNode body) {
        RetrievalModel old = id == null ? null : require(id, null);
        RetrievalModel item = old == null ? new RetrievalModel() : old;
        item.name = required(body, "name", 120);
        String type = required(body, "modelType", 20);
        if (!List.of("EMBEDDING", "RERANK").contains(type))
            throw new IllegalArgumentException("模型类型无效");
        String provider = required(body, "provider", 30);
        adapter(provider);
        String model = required(body, "model", 120);
        String url = allowedUrl(required(body, "baseUrl", 500), false);
        int dimension = body.path("dimension").asInt(1024);
        if ("EMBEDDING".equals(type) && (dimension < 64 || dimension > 4096))
            throw new IllegalArgumentException("向量维度应在 64 至 4096 之间");
        if (old != null
                && used(id)
                && (!old.model.equals(model)
                        || !old.provider.equals(provider)
                        || !old.modelType.equals(type)
                        || !Objects.equals(old.dimension, dimension)
                        || !old.baseUrl.equals(url)))
            throw new IllegalArgumentException("模型已被知识库或记忆库使用，请先解除引用后再修改模型或维度");
        String key = body.path("apiKey").asText("").trim();
        if (key.length() > 4096 || (old == null && key.isEmpty()))
            throw new IllegalArgumentException("请输入有效的 API Key");
        item.modelType = type;
        item.provider = provider;
        item.model = model;
        item.baseUrl = url;
        item.dimension = dimension;
        if (!key.isEmpty()) item.keyCiphertext = cipher.encrypt(key);
        item.updatedAt = LocalDateTime.now();
        if (old == null) {
            item.createdAt = item.updatedAt;
            models.insert(item);
        } else models.updateById(item);
        return view(item);
    }

    public void delete(long id) {
        require(id, null);
        if (used(id)) throw new IllegalArgumentException("模型已被知识库或记忆库使用，请先解除引用");
        models.deleteById(id);
    }

    public Map<String, Object> test(long id) {
        RetrievalModel model = require(id, null);
        if ("EMBEDDING".equals(model.modelType)) {
            List<List<Double>> vectors = embed(id, List.of("知识库连接测试"), true);
            return Map.of("connected", true, "message", "向量模型连接成功，维度：" + vectors.get(0).size());
        }
        List<Map<String, Object>> result = rerank(id, "知识库", List.of("知识库支持文档检索", "今天的天气"), 2);
        return Map.of("connected", true, "message", "重排序模型连接成功，返回 " + result.size() + " 条结果");
    }

    public RetrievalModel require(long id, String type) {
        RetrievalModel item = models.selectById(id);
        if (item == null || (type != null && !type.equals(item.modelType)))
            throw new IllegalArgumentException("检索模型不存在或类型不匹配");
        return item;
    }

    public List<List<Double>> embed(long id, List<String> texts, boolean query) {
        RetrievalModel item = require(id, "EMBEDDING");
        allowedUrl(item.baseUrl, false);
        return adapter(item.provider).embed(item, cipher.decrypt(item.keyCiphertext), texts, query);
    }

    public List<Map<String, Object>> rerank(
            long id, String query, List<String> documents, int topN) {
        RetrievalModel item = require(id, "RERANK");
        allowedUrl(item.baseUrl, false);
        return adapter(item.provider)
                .rerank(item, cipher.decrypt(item.keyCiphertext), query, documents, topN);
    }

    /** 原始租户沿用原有配置 ID，其他工作区使用独立的配置行。 */
    private long vectorConfigId() {
        long tenant = TenantContext.require();
        return tenant == 0 ? -1L : tenant;
    }

    public Map<String, Object> vectorConfig() {
        VectorConfig item = vectors.selectById(vectorConfigId());
        if (item == null)
            return Map.of(
                    "id", vectorConfigId(), "configured", false, "name", "本地 Milvus", "baseUrl", "http://127.0.0.1:19530");
        return Map.of("id", item.id, "configured", true, "name", item.name, "baseUrl", item.baseUrl);
    }

    public Map<String, Object> saveVectorConfig(JsonNode body) {
        VectorConfig item = vectors.selectById(vectorConfigId());
        boolean create = item == null;
        if (create) {
            item = new VectorConfig();
            item.id = vectorConfigId();
            item.createdAt = LocalDateTime.now();
        }
        item.name = required(body, "name", 120);
        item.baseUrl = allowedUrl(required(body, "baseUrl", 500), true);
        String token = body.path("token").asText("").trim();
        if (token.length() > 4096 || (create && token.isEmpty()))
            throw new IllegalArgumentException("请输入 Milvus 用户名和密码");
        if (!token.isEmpty()) item.tokenCiphertext = cipher.encrypt(token);
        item.updatedAt = LocalDateTime.now();
        if (create) vectors.insert(item);
        else vectors.updateById(item);
        return vectorConfig();
    }

    public Map<String, Object> testVectorConfig() {
        vectorRequest("/v2/vectordb/collections/list", Map.of());
        return Map.of("connected", true, "message", "Milvus 连接成功");
    }

    public JsonNode vectorRequest(String path, Object body) {
        VectorConfig item = vectors.selectById(vectorConfigId());
        if (item == null) throw new IllegalStateException("请先在模型配置中配置向量数据库");
        String safeBaseUrl = allowedUrl(item.baseUrl, true);
        if (!path.startsWith("/v2/vectordb/")) throw new IllegalArgumentException("向量数据库接口无效");
        try {
            HttpRequest request =
                    HttpRequest.newBuilder(URI.create(safeBaseUrl + path))
                            .timeout(Duration.ofSeconds(30))
                            .header("Content-Type", "application/json")
                            .header(
                                    "Authorization",
                                    "Bearer " + cipher.decrypt(item.tokenCiphertext))
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            json.writeValueAsString(body)))
                            .build();
            HttpResponse<String> response =
                    client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200)
                throw new IllegalStateException("Milvus 连接失败，HTTP " + response.statusCode());
            JsonNode result = json.readTree(response.body());
            if (result.path("code").asInt(-1) != 0)
                throw new IllegalStateException("Milvus 操作失败，错误码 " + result.path("code").asText());
            return result.path("data");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Milvus 调用已中断", error);
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("Milvus 调用失败，请检查连接配置", error);
        }
    }

    private boolean used(long id) {
        return knowledge.selectCount(
                                new QueryWrapper<KnowledgeSettings>().eq("embedding_model_id", id))
                        > 0
                || knowledge.selectCount(
                                new QueryWrapper<KnowledgeSettings>().eq("rerank_model_id", id))
                        > 0
                || memoryConfigs.selectCount(
                                new QueryWrapper<MemorySemanticConfig>()
                                        .eq("embedding_model_id", id))
                        > 0
                || memoryConfigs.selectCount(
                                new QueryWrapper<MemorySemanticConfig>()
                                        .eq("rerank_model_id", id))
                        > 0;
    }

    private RetrievalAdapter adapter(String provider) {
        for (RetrievalAdapter item : adapters) if (item.provider().equals(provider)) return item;
        throw new IllegalArgumentException("暂不支持该检索模型服务商");
    }

    private Map<String, Object> view(RetrievalModel item) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("id", item.id);
        result.put("name", item.name);
        result.put("modelType", item.modelType);
        result.put("provider", item.provider);
        result.put("model", item.model);
        result.put("baseUrl", item.baseUrl);
        result.put("dimension", item.dimension);
        result.put("keyConfigured", true);
        return result;
    }

    private String required(JsonNode body, String key, int max) {
        String value = body.path(key).asText("").trim();
        if (value.isEmpty() || value.length() > max)
            throw new IllegalArgumentException(key + "不能为空或超出长度限制");
        return value;
    }

    private String safeUrl(String value) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (Exception error) {
            throw new IllegalArgumentException("服务地址无效");
        }
        boolean local =
                "127.0.0.1".equals(uri.getHost()) || "localhost".equalsIgnoreCase(uri.getHost());
        if (uri.getHost() == null
                || uri.getUserInfo() != null
                || uri.getQuery() != null
                || uri.getFragment() != null
                || !("https".equalsIgnoreCase(uri.getScheme())
                        || (local && "http".equalsIgnoreCase(uri.getScheme()))))
            throw new IllegalArgumentException("服务地址必须使用 HTTPS，本地服务可使用 HTTP");
        return value.replaceAll("/+$", "");
    }

    /** 租户配置只能访问平台允许的服务地址，避免借配置访问服务器内部网络。 */
    private String allowedUrl(String value, boolean vector) {
        String normalized = safeUrl(value);
        URI uri = URI.create(normalized);
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        if (!path.matches("/[A-Za-z0-9/_-]*") && !path.isEmpty())
            throw new IllegalArgumentException("服务地址路径无效");
        if (vector && !path.isEmpty() && !"/".equals(path))
            throw new IllegalArgumentException("向量服务地址不能包含路径");
        int port = uri.getPort() < 0 ? ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80) : uri.getPort();
        String actual = uri.getHost().toLowerCase(Locale.ROOT) + ":" + port;
        String list = vector ? allowedVectorHosts : allowedRetrievalHosts;
        boolean permitted = false;
        for (String host : list.split(",")) if (actual.equalsIgnoreCase(host.trim())) permitted = true;
        if (!permitted) throw new IllegalArgumentException("服务地址未在平台允许的主机列表中");
        return normalized;
    }
}
