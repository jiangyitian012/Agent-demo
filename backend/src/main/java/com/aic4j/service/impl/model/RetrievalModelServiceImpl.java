package com.aic4j.service.impl.model;

import com.aic4j.service.impl.outbound.OutboundLimits;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.model.CompatibleRetrievalAdapter;
import com.aic4j.model.ModelEndpoints;
import com.aic4j.model.ProviderCatalog;
import com.aic4j.model.RetrievalAdapter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import com.aic4j.security.SecretCipher;
import com.aic4j.security.TenantContext;
import com.aic4j.service.RetrievalModelService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import com.aic4j.model.ModelHttp;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 管理向量化、重排序模型及 Milvus 连接配置，并通过服务商适配器执行检索模型调用。
 * 模型密钥和向量存储凭据加密保存；调用前再次检查目标地址是否属于平台允许的主机。
 */
@Service
public class RetrievalModelServiceImpl implements RetrievalModelService {
    private final RetrievalModelMapper models;
    private final VectorConfigMapper vectors;
    private final KnowledgeSettingsMapper knowledge;
    private final MemorySemanticConfigMapper memoryConfigs;
    private final SecretCipher cipher;
    private final ObjectMapper json;
    private final List<RetrievalAdapter> adapters;
    @Autowired private ModelEndpoints endpoints;
    @Autowired private OutboundLimits limits;
    @Value("${app.security.allowed-retrieval-hosts:dashscope.aliyuncs.com:443,dashscope-intl.aliyuncs.com:443,dashscope-us.aliyuncs.com:443}")
    private String allowedRetrievalHosts = "dashscope.aliyuncs.com:443,dashscope-intl.aliyuncs.com:443,dashscope-us.aliyuncs.com:443";
    @Value("${app.security.allowed-vector-hosts:127.0.0.1:19530,localhost:19530}")
    private String allowedVectorHosts = "127.0.0.1:19530,localhost:19530";

    /**
     * 注入检索配置、资源引用、凭据保护、JSON 和服务商适配器依赖。
     * @param models 检索模型配置表，保存向量化与重排序模型连接配置对应的数据访问接口。
     * @param vectors 向量数据库连接配置表，保存连接地址和加密后的访问凭据对应的数据访问接口。
     * @param knowledge 知识库检索设置表，保存切片策略、向量模型和重排序模型对应的数据访问接口。
     * @param memoryConfigs 记忆语义索引配置表，保存向量模型和启用状态对应的数据访问接口。
     * @param cipher 加密和解密受保护配置或任务载荷的组件。
     * @param json 处理 JSON 序列化和解析的工具。
     * @param adapters 各服务商的向量化和重排序适配器列表
     */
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

    /**
     * 查询当前租户的检索模型，按标识倒序返回，结果不包含密钥。
     *
     * @return 向量化和重排序模型的配置视图列表
     */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (RetrievalModel item :
                models.selectList(new QueryWrapper<RetrievalModel>().orderByDesc("id")))
            result.add(view(item));
        return result;
    }

    /**
     * 创建或更新向量化、重排序模型，校验服务商适配器、地址及向量维度。
     * 模型已被知识库或记忆库引用时，禁止直接修改模型、服务商、类型、地址或维度。
     *
     * @param id 更新时的模型配置标识；null 表示创建
     * @param body 名称、类型、服务商、模型、地址、维度及可选新密钥
     * @return 不包含密钥的检索模型配置视图
     */
    @Transactional
    public Map<String, Object> save(Long id, JsonNode body) {
        // 锁定旧配置，防止并发修改地址时误复用另一次保存的密钥。
        RetrievalModel old = id == null ? null : models.selectOne(
                new QueryWrapper<RetrievalModel>().eq("id", id).last("FOR UPDATE"));
        if (id != null && old == null) throw new IllegalArgumentException("检索模型不存在");
        RetrievalModel item = old == null ? new RetrievalModel() : old;
        item.name = required(body, "name", 120);
        String type = required(body, "modelType", 20);
        if (!List.of("EMBEDDING", "RERANK").contains(type))
            throw new IllegalArgumentException("模型类型无效");
        String provider = ProviderCatalog.require(required(body, "provider", 30)).code();
        String model = required(body, "model", 120);
        String url = retrievalUrl(provider, type, required(body, "baseUrl", 500));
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
        boolean clear = body.path("clearKey").asBoolean(false);
        if (key.length() > 4096 || key.contains("\n") || key.contains("\r") || (clear && !key.isEmpty()))
            throw new IllegalArgumentException("请输入有效的 API Key");
        if (old != null && hasKey(old) && (!old.provider.equals(provider) || !old.baseUrl.equals(url))
                && key.isEmpty() && !clear)
            throw new IllegalArgumentException("更换厂商或地址时请重新输入密钥或明确清空旧密钥");
        if (clear || old == null) item.keyCiphertext = "";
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

    /**
     * 删除未被知识库或记忆库引用的检索模型配置。
     *
     * @param id 待删除的检索模型配置标识
     */
    public void delete(long id) {
        require(id, null);
        if (used(id)) throw new IllegalArgumentException("模型已被知识库或记忆库使用，请先解除引用");
        models.deleteById(id);
    }

    /**
     * 执行一次真实模型连通测试：向量模型生成测试向量，重排序模型对两段文本排序。
     *
     * @param id 待测试的检索模型配置标识
     * @return 连通状态及返回维度或排序结果数量的提示
     */
    public Map<String, Object> test(long id) {
        RetrievalModel model = require(id, null);
        if ("EMBEDDING".equals(model.modelType)) {
            List<List<Double>> vectors = embed(id, List.of("知识库连接测试"), true);
            return Map.of("connected", true, "message", "向量模型连接成功，维度：" + vectors.get(0).size());
        }
        List<Map<String, Object>> result = rerank(id, "知识库", List.of("知识库支持文档检索", "今天的天气"), 2);
        return Map.of("connected", true, "message", "重排序模型连接成功，返回 " + result.size() + " 条结果");
    }

    /**
     * 读取检索模型配置，并按需检查模型类型。
     *
     * @param id 检索模型配置标识
     * @param type 要求的 EMBEDDING 或 RERANK 类型；null 表示不限制
     * @return 校验通过的检索模型实体
     */
    public RetrievalModel require(long id, String type) {
        RetrievalModel item = models.selectById(id);
        if (item == null || (type != null && !type.equals(item.modelType)))
            throw new IllegalArgumentException("检索模型不存在或类型不匹配");
        if (type != null && !ready(item)) throw new IllegalArgumentException("请先补充检索模型的 API Key");
        return item;
    }

    /**
     * 检查向量模型及服务地址，解密密钥并委托对应适配器向量化文本。
     *
     * @param id EMBEDDING 模型配置标识
     * @param texts 待向量化文本列表
     * @param query 是否将文本作为检索问题而非待索引文档
     * @return 与输入文本对应的浮点向量列表
     */
    public List<List<Double>> embed(long id, List<String> texts, boolean query) {
        RetrievalModel item = require(id, "EMBEDDING");
        item.baseUrl = retrievalUrl(item.provider, item.modelType, item.baseUrl);
        try (OutboundLimits.Permit permit = limits.acquire()) {
            return adapter(item.provider).embed(item, keyOf(item), texts, query);
        }
    }

    /**
     * 检查重排序模型及服务地址，解密密钥并委托对应适配器排序候选文本。
     *
     * @param id RERANK 模型配置标识
     * @param query 用户检索问题
     * @param documents 待排序的候选文本
     * @param topN 最多保留的结果数
     * @return 适配器返回的候选索引和相关性分数等信息
     */
    public List<Map<String, Object>> rerank(
            long id, String query, List<String> documents, int topN) {
        RetrievalModel item = require(id, "RERANK");
        item.baseUrl = retrievalUrl(item.provider, item.modelType, item.baseUrl);
        try (OutboundLimits.Permit permit = limits.acquire()) {
            return adapter(item.provider).rerank(item, keyOf(item), query, documents, topN);
        }
    }

    /**
     * 根据当前租户确定向量数据库配置行；平台范围使用 -1，其余租户使用各自标识。
     *
     * @return 当前范围的向量配置行标识
     */
    private long vectorConfigId() {
        long tenant = TenantContext.require();
        return tenant == 0 ? -1L : tenant;
    }

    /**
     * 读取当前租户的向量数据库连接信息；未配置时返回默认展示地址及 configured=false。
     *
     * @return 不包含凭据的配置视图
     */
    public Map<String, Object> vectorConfig() {
        VectorConfig item = vectors.selectById(vectorConfigId());
        if (item == null)
            return Map.of(
                    "id", vectorConfigId(), "configured", false, "name", "本地 Milvus", "baseUrl", "http://127.0.0.1:19530");
        return Map.of("id", item.id, "configured", true, "name", item.name, "baseUrl", item.baseUrl);
    }

    /**
     * 创建或更新当前租户的 Milvus 连接配置，校验允许的主机并加密保存新凭据。
     * 更新时未提供凭据则保留原值。
     *
     * @param body 包含名称、baseUrl 和可选 token 的请求
     * @return 不包含凭据的向量数据库配置视图
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> saveVectorConfig(JsonNode body) {
        // 锁住当前租户的连接配置，避免两次并发编辑交错覆盖地址与凭据。
        VectorConfig item = vectors.selectOne(new QueryWrapper<VectorConfig>()
                .eq("id", vectorConfigId()).last("FOR UPDATE"));
        boolean create = item == null;
        if (create) {
            item = new VectorConfig();
            item.id = vectorConfigId();
            item.createdAt = LocalDateTime.now();
        }
        item.name = required(body, "name", 120);
        String prior = item.baseUrl;
        item.baseUrl = allowedUrl(required(body, "baseUrl", 500), true);
        String token = body.path("token").asText("").trim();
        if (!create && !item.baseUrl.equals(prior) && token.isEmpty())
            throw new IllegalArgumentException("更换 Milvus 地址需要重新填写凭据");
        if (token.length() > 4096 || (create && token.isEmpty()))
            throw new IllegalArgumentException("请输入 Milvus 用户名和密码");
        if (!token.isEmpty()) item.tokenCiphertext = cipher.encrypt(token);
        item.updatedAt = LocalDateTime.now();
        if (create) vectors.insert(item);
        else vectors.updateById(item);
        return vectorConfig();
    }

    /**
     * 请求 Milvus 集合列表，验证当前租户的向量数据库连接。
     *
     * @return 成功状态及提示信息
     */
    public Map<String, Object> testVectorConfig() {
        vectorRequest("/v2/vectordb/collections/list", Map.of());
        return Map.of("connected", true, "message", "Milvus 连接成功");
    }

    /**
     * 使用当前租户的配置向 Milvus 发送 JSON 请求，并校验 HTTP 状态与业务错误码。
     * 仅允许预定接口前缀和平台允许的服务主机；线程中断时恢复中断标记。
     *
     * @param path 以 /v2/vectordb/ 开头的接口路径
     * @param body 可序列化为 JSON 的请求体
     * @return Milvus 响应中的 data 节点
     */
    public JsonNode vectorRequest(String path, Object body) {
        VectorConfig item = vectors.selectById(vectorConfigId());
        if (item == null) throw new IllegalStateException("请先在模型配置中配置向量数据库");
        String safeBaseUrl = allowedUrl(item.baseUrl, true);
        if (path == null || !path.matches("/v2/vectordb/[a-zA-Z0-9/_-]+"))
            throw new IllegalArgumentException("向量数据库接口无效");
        // Milvus 与模型、工具共用实例和租户并发上限。超时或异常时同样归还配额。
        try (OutboundLimits.Permit permit = limits.acquire()) {
            return ModelHttp.vectorData(json, safeBaseUrl + path, cipher.decrypt(item.tokenCiphertext), body);
        }
    }

    /**
     * 检查检索模型是否被知识库或长期记忆语义配置引用。
     *
     * @param id 检索模型配置标识
     * @return 被任一向量化或重排序配置引用时为 true
     */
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

    /**
     * 按服务商编码选择检索模型适配器，没有匹配实现时拒绝调用。
     *
     * @param provider 模型服务商编码
     * @return 匹配的向量化和重排序适配器
     */
    private RetrievalAdapter adapter(String provider) {
        for (RetrievalAdapter item : adapters) if (item.provider().equals(provider)) return item;
        return new CompatibleRetrievalAdapter(provider, json);
    }

    /** 保存、测试和真实检索都要校验能力及目标主机，百炼继续使用原有地域白名单。 */
    private String retrievalUrl(String provider, String type, String raw) {
        String base = ProviderCatalog.require(provider).retrievalBase(type);
        if (base == null) throw new IllegalArgumentException("服务商未提供此类检索适配器");
        if ("BAILIAN".equals(provider)) return allowedUrl(raw, false);
        return endpoints.validate(raw, base, true);
    }

    /** 未填写的草稿不尝试解密，Ollama 本地部署允许无密钥。 */
    private boolean hasKey(RetrievalModel item) {
        return item.keyCiphertext != null && !item.keyCiphertext.isBlank();
    }

    /** 仅表示配置项齐全，是否联网可用以测试结果为准。 */
    private boolean ready(RetrievalModel item) {
        return hasKey(item) || !ProviderCatalog.require(item.provider).keyRequired();
    }

    /** 只在准备调用模型时解密。 */
    private String keyOf(RetrievalModel item) {
        return hasKey(item) ? cipher.decrypt(item.keyCiphertext) : "";
    }

    /**
     * 将模型配置转换为不暴露密钥的接口视图。
     *
     * @param item 检索模型配置实体
     * @return 模型名称、类型、服务商、地址及维度等字段
     */
    private Map<String, Object> view(RetrievalModel item) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("id", item.id);
        result.put("name", item.name);
        result.put("modelType", item.modelType);
        result.put("provider", item.provider);
        result.put("model", item.model);
        result.put("baseUrl", item.baseUrl);
        result.put("dimension", item.dimension);
        result.put("keyConfigured", hasKey(item));
        result.put("ready", ready(item));
        return result;
    }

    /**
     * 读取并校验必填文本，去除首尾空白，拒绝空值或超长值。
     *
     * @param body 请求 JSON 数据
     * @param key 字段名称
     * @param max 最大字符数
     * @return 规范化后的文本
     */
    private String required(JsonNode body, String key, int max) {
        String value = body.path(key).asText("").trim();
        if (value.isEmpty() || value.length() > max)
            throw new IllegalArgumentException(key + "不能为空或超出长度限制");
        return value;
    }

    /**
     * 校验服务 URL 的协议和组成：远程要求 HTTPS，本地允许 HTTP，不接受用户信息、查询或片段。
     *
     * @param value 请求的服务地址
     * @return 去除尾部斜杠后的地址
     */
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

    /**
     * 校验 URL 路径，并根据调用类型检查主机和端口是否在平台允许列表中。
     * 向量数据库地址不能包含非根路径。
     *
     * @param value 待校验的服务地址
     * @param vector true 使用向量数据库主机列表，false 使用检索模型主机列表
     * @return 校验后的服务地址
     */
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
