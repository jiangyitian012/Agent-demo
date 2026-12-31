package com.aic4j.service.impl.memory;

import com.aic4j.service.impl.retrieval.RecallThreshold;
import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.service.MemorySemanticService;
import com.aic4j.service.RetrievalModelService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 长期记忆语义排序与向量索引服务。
 * MySQL 保存可重建的记忆向量；调用方先按记忆库和实体筛选候选，本服务再执行向量、文本和可选重排序。
 */
@Service
public class MemorySemanticServiceImpl implements MemorySemanticService {
    private final MemorySemanticConfigMapper configs;
    private final MemoryVectorMapper vectors;
    private final MemoryLibraryMapper libraries;
    private final MemoryEntryMapper entries;
    private final MemoryDetailMapper details;
    private final RetrievalModelMapper retrievalModels;
    private final RetrievalModelService models;
    private final ObjectMapper json;
    @Value("${app.memory.min-semantic-score:0.30}")
    private double minSemanticScore = 0.30;
    @Value("${app.memory.min-rerank-score:0.50}")
    private double minRerankScore = 0.50;
    @Value("${app.memory.rerank-relative-gap:0.22}")
    private double rerankRelativeGap = 0.22;

    /**
     * 注入语义配置、记忆条目、向量数据、检索模型和 JSON 工具。
     * @param configs 记忆语义索引配置表，保存向量模型和启用状态对应的数据访问接口。
     * @param vectors 记忆向量表，保存向量模型标识、向量维度和向量内容对应的数据访问接口。
     * @param libraries 记忆库基础信息表，保存记忆库名称和描述对应的数据访问接口。
     * @param entries 长期记忆条目表，按记忆库和用户标识保存记忆内容对应的数据访问接口。
     * @param details 记忆详情表，保存条目类型、规则字段和有效期状态对应的数据访问接口。
     * @param retrievalModels 检索模型配置表，保存向量化与重排序模型连接配置对应的数据访问接口。
     * @param models 向量、重排序模型和向量数据库调用服务。
     * @param json 处理 JSON 序列化和解析的工具。
     */
    public MemorySemanticServiceImpl(
            MemorySemanticConfigMapper configs,
            MemoryVectorMapper vectors,
            MemoryLibraryMapper libraries,
            MemoryEntryMapper entries,
            MemoryDetailMapper details,
            RetrievalModelMapper retrievalModels,
            RetrievalModelService models,
            ObjectMapper json) {
        this.configs = configs;
        this.vectors = vectors;
        this.libraries = libraries;
        this.entries = entries;
        this.details = details;
        this.retrievalModels = retrievalModels;
        this.models = models;
        this.json = json;
    }

    /**
     * 读取记忆库的语义模型配置，并统计有效记忆中已有匹配向量的数量。
     *
     * @param libraryId 记忆库标识
     * @return 启用状态、向量与重排序模型、可索引条数和已索引条数
     */
    public Map<String, Object> config(long libraryId) {
        requireLibrary(libraryId);
        MemorySemanticConfig config = configs.selectById(libraryId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("enabled", config != null && Boolean.TRUE.equals(config.enabled));
        result.put("embeddingModelId", config == null ? null : config.embeddingModelId);
        result.put("rerankModelId", config == null ? null : config.rerankModelId);
        result.put("effectiveRerankModelId", config == null ? null : rerankModel(config));
        long indexed = 0;
        long eligible = 0;
        if (config != null) {
            for (MemoryEntry item :
                    entries.selectList(
                            new QueryWrapper<MemoryEntry>().eq("library_id", libraryId))) {
                MemoryDetail detail = details.selectById(item.id);
                if (!active(detail)) continue;
                eligible++;
                MemoryVector vector = vectors.selectById(item.id);
                if (valid(vector, item, config.embeddingModelId)) indexed++;
            }
        }
        result.put("eligibleCount", eligible);
        result.put("indexedCount", indexed);
        return result;
    }

    /**
     * 更新语义配置并保留已有的重排序模型选择；是否启用由另一重载处理。
     *
     * @param libraryId 记忆库标识
     * @param modelId 向量模型配置标识；启用时必填
     * @param enabled 是否启用语义索引
     */
    @Transactional
    public void saveConfig(long libraryId, Long modelId, boolean enabled) {
        MemorySemanticConfig previous = configs.selectById(libraryId);
        saveConfig(libraryId, modelId, previous == null ? null : previous.rerankModelId, enabled);
    }

    /**
     * 保存记忆库的向量与可选重排序模型；启用前校验模型类型。
     * 关闭语义索引时删除该库的向量副本和语义配置，原始记忆条目保留。
     *
     * @param libraryId 记忆库标识
     * @param modelId 向量模型配置标识；启用时必填
     * @param rerankId 可选的重排序模型配置标识
     * @param enabled 是否启用语义索引
     */
    @Transactional
    public void saveConfig(long libraryId, Long modelId, Long rerankId, boolean enabled) {
        requireLibrary(libraryId);
        if (!enabled) {
            removeLibrary(libraryId);
            return;
        }
        if (modelId == null) throw new IllegalArgumentException("请选择向量模型");
        models.require(modelId, "EMBEDDING");
        if (rerankId != null) models.require(rerankId, "RERANK");
        MemorySemanticConfig config = configs.selectById(libraryId);
        if (config == null) {
            config = new MemorySemanticConfig();
            config.id = libraryId;
            config.embeddingModelId = modelId;
            config.rerankModelId = rerankId;
            config.enabled = true;
            config.updatedAt = LocalDateTime.now();
            configs.insert(config);
        } else {
            config.embeddingModelId = modelId;
            config.rerankModelId = rerankId;
            config.enabled = true;
            config.updatedAt = LocalDateTime.now();
            configs.updateById(config);
        }
    }

    /**
     * 删除单条记忆的可重建向量副本，不删除记忆正文。
     *
     * @param entryId 记忆条目标识
     */
    public void remove(long entryId) {
        vectors.deleteById(entryId);
    }

    /**
     * 删除指定记忆库的向量副本及语义配置，不删除原始记忆条目。
     *
     * @param libraryId 记忆库标识
     */
    public void removeLibrary(long libraryId) {
        for (MemoryEntry item :
                entries.selectList(new QueryWrapper<MemoryEntry>().eq("library_id", libraryId)))
            vectors.deleteById(item.id);
        configs.deleteById(libraryId);
    }

    /**
     * 对已按实体范围过滤的长期记忆候选进行相关性排序。
     *
     * @param libraryId 当前记忆库标识
     * @param query 本轮检索问题
     * @param candidates 调用方已按权限、实体和状态筛选的记忆候选
     * @return 使用向量、文本和可用重排序模型处理后的候选列表
     */
    public List<MemoryEntry> rank(long libraryId, String query, List<MemoryEntry> candidates) {
        return rankForDebug(libraryId, query, candidates, null);
    }

    /**
     * 对记忆候选排序，并在 trace 非空时记录实际使用的模式、分数和降级原因。
     *
     * @param libraryId 当前记忆库标识
     * @param query 本轮检索问题
     * @param candidates 已限定实体和有效状态的记忆候选
     * @param trace 可选的调试信息输出映射
     * @return 排序并按相关性筛选的记忆条目
     */
    public List<MemoryEntry> rankForDebug(
            long libraryId, String query, List<MemoryEntry> candidates, Map<String, Object> trace) {
        return rankForDebug(libraryId, query, candidates, trace, Map.of());
    }

    /**
     * 对已授权的记忆候选执行向量粗排、文本匹配和可选重排序。
     * 向量缺失或模型不可用时使用文本匹配；具体问题按相关性阈值筛选并最多保留 5 条，
     * 概览问题保留更多类型供上层均衡选择。
     *
     * @param libraryId 当前记忆库标识
     * @param query 本轮检索问题；为空时保留原候选顺序
     * @param candidates 已完成实体、规则和有效期筛选的候选记忆
     * @param trace 非空时接收语义模式、分数、阈值及降级原因
     * @param fieldNames 记忆条目标识到画像字段名称的映射，参与文本匹配和重排序
     * @return 实际保留并排序后的记忆候选
     */
    public List<MemoryEntry> rankForDebug(
            long libraryId, String query, List<MemoryEntry> candidates,
            Map<String, Object> trace, Map<Long, String> fieldNames) {
        List<MemoryEntry> result = new ArrayList<MemoryEntry>(candidates);
        if (result.isEmpty() || query == null || query.isBlank()) {
            if (trace != null) {
                trace.put("mode", "NOT_RUN");
                trace.put("reason", "没有候选或查询为空");
            }
            return result;
        }
        MemorySemanticConfig config = configs.selectById(libraryId);
        final Map<Long, Double> scores = new HashMap<Long, Double>();
        String reason = config == null || !Boolean.TRUE.equals(config.enabled) ? "未启用语义索引" : "";
        // 只读取当前候选对应的有效向量；模型不可用时清空语义分数并继续文本排序。
        if (config != null && Boolean.TRUE.equals(config.enabled)) {
            try {
                List<Double> queryVector =
                        models.embed(
                                        config.embeddingModelId,
                                        List.of(query.substring(0, Math.min(query.length(), 2000))),
                                        true)
                                .get(0);
                for (MemoryEntry item : result) {
                    MemoryVector vector = vectors.selectById(item.id);
                    if (!valid(vector, item, config.embeddingModelId)
                            || vector.dimension != queryVector.size()) continue;
                    scores.put(item.id, cosine(queryVector, json.readTree(vector.vectorJson)));
                }
                if (scores.size() != result.size()) reason = "部分记忆向量尚未就绪，其余条目使用文本匹配";
            } catch (Exception ignored) {
                scores.clear();
                reason = "向量模型不可用，使用文本排序";
            }
        }
        if (trace != null) {
            trace.put("mode", scores.isEmpty() ? "LEXICAL" : scores.size() == result.size() ? "SEMANTIC" : "PARTIAL_SEMANTIC");
            trace.put("reason", reason);
            trace.put("embeddingModelId", config == null ? null : config.embeddingModelId);
            // LangGraph4j 检查点只接受字符串形式的 Map 键。
            Map<String, Double> serializableScores = new LinkedHashMap<String, Double>();
            for (Map.Entry<Long, Double> score : scores.entrySet())
                serializableScores.put(String.valueOf(score.getKey()), score.getValue());
            trace.put("semanticScores", serializableScores);
        }
        final String normalized = query.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        boolean broad = MemoryRelevance.broad(query);
        // 先按向量粗排，限制送往重排序模型的候选数量。
        Collections.sort(
                result,
                new Comparator<MemoryEntry>()
                {
                    /**
                     * 先按语义分数降序，再按文本匹配分数降序；仍相同时较新的条目优先。
                     *
                     * @param first 第一个记忆候选
                     * @param second 第二个记忆候选
                     * @return 符合 Comparator 约定的比较结果
                     */
                    public int compare(MemoryEntry first, MemoryEntry second) {
                        double a = scores.getOrDefault(first.id, -1.0);
                        double b = scores.getOrDefault(second.id, -1.0);
                        int semantic = Double.compare(b, a);
                        if (semantic != 0) return semantic;
                        int lexical =
                                Integer.compare(
                                        lexical(normalized, second.content + " " + fieldNames.getOrDefault(second.id, "")),
                                        lexical(normalized, first.content + " " + fieldNames.getOrDefault(first.id, "")));
                        return lexical != 0 ? lexical : Long.compare(second.id, first.id);
                    }
                });
        if (result.size() > 20) result = new ArrayList<MemoryEntry>(result.subList(0, 20));
        final Map<Long, Double> rerankScores = new HashMap<Long, Double>();
        Long rerankId = config == null || !Boolean.TRUE.equals(config.enabled) ? null : rerankModel(config);
        String rerankStatus = rerankId == null ? "NOT_CONFIGURED" : "SUCCESS";
        // 重排序只处理粗排后的前 20 条；结果不完整或分数无效时放弃该轮重排序。
        if (rerankId != null) {
            try {
                List<String> documents = new ArrayList<String>();
                for (MemoryEntry item : result)
                    documents.add(fieldNames.getOrDefault(item.id, "") + "\n" + item.content);
                for (Map<String, Object> hit : models.rerank(rerankId, query, documents, documents.size())) {
                    Object indexValue = hit.get("index"); Object scoreValue = hit.get("score");
                    if (!(indexValue instanceof Number) || !(scoreValue instanceof Number))
                        throw new IllegalStateException("重排序结果格式无效");
                    int index = ((Number) indexValue).intValue();
                    double value = ((Number) scoreValue).doubleValue();
                    if (index < 0 || index >= result.size() || !Double.isFinite(value) || value < 0 || value > 1)
                        throw new IllegalStateException("重排序结果无效");
                    rerankScores.put(result.get(index).id, value);
                }
                if (rerankScores.size() != result.size()) throw new IllegalStateException("重排序结果不完整");
            } catch (RuntimeException error) {
                rerankScores.clear();
                rerankStatus = "FAILED";
                reason = reason.isEmpty() ? "记忆重排序不可用，使用向量或文本排序" : reason + "；记忆重排序不可用";
            }
        }
        List<Double> shortlistedScores = new ArrayList<Double>();
        for (MemoryEntry item : result) if (scores.containsKey(item.id)) shortlistedScores.add(scores.get(item.id));
        double threshold = rerankScores.isEmpty()
                ? RecallThreshold.cutoff(shortlistedScores, minSemanticScore, 0.10)
                : RecallThreshold.cutoff(rerankScores.values(), minRerankScore, rerankRelativeGap);
        // 具体问题过滤掉低于相关性阈值的候选；概览问题保留多种类型的候选。
        Iterator<MemoryEntry> iterator = result.iterator();
        while (iterator.hasNext() && !broad) {
            MemoryEntry item = iterator.next();
            Double reranked = rerankScores.get(item.id);
            Double semantic = scores.get(item.id);
            if (reranked != null ? reranked < threshold
                    : semantic != null ? semantic < threshold
                    : lexical(normalized, item.content + " " + fieldNames.getOrDefault(item.id, "")) == 0)
                iterator.remove();
        }
        if (!rerankScores.isEmpty()) {
            Collections.sort(result, new Comparator<MemoryEntry>()
            {
                /**
                 * 按重排序分数降序排列；分数相同时较新的条目优先。
                 *
                 * @param first 第一个记忆候选
                 * @param second 第二个记忆候选
                 * @return 符合 Comparator 约定的比较结果
                 */
                public int compare(MemoryEntry first, MemoryEntry second) {
                    int order = Double.compare(rerankScores.get(second.id), rerankScores.get(first.id));
                    return order != 0 ? order : Long.compare(second.id, first.id);
                }
            });
        }
        if (!broad && result.size() > 5) result = new ArrayList<MemoryEntry>(result.subList(0, 5));
        if (trace != null) {
            Map<String, Double> serializable = new LinkedHashMap<String, Double>();
            for (Map.Entry<Long, Double> score : rerankScores.entrySet())
                serializable.put(String.valueOf(score.getKey()), score.getValue());
            trace.put("rerankStatus", rerankStatus); trace.put("rerankModelId", rerankId);
            trace.put("rerankScores", serializable); trace.put("relevanceThreshold", threshold);
            trace.put("minSemanticScore", minSemanticScore); trace.put("matchedCount", result.size());
            trace.put("reason", reason);
        }
        return result;
    }

    /** 未指定时只在当前租户恰有一个重排序模型时自动选用。
     * @param config 智能体配置。
     * @return 返回转换或统计得到的数值。
     */
    private Long rerankModel(MemorySemanticConfig config) {
        if (config.rerankModelId != null) return config.rerankModelId;
        List<RetrievalModel> available = retrievalModels.selectList(new QueryWrapper<RetrievalModel>()
                .select("id", "model_type").eq("model_type", "RERANK").orderByAsc("id").last("LIMIT 2"));
        return available.size() == 1 ? available.get(0).id : null;
    }

    /**
     * 为启用语义检索的记忆库补建向量：每轮每个库最多处理一条缺失或过期的有效记忆。
     * 模型暂时不可用时保留原始记忆，后续调度可再次尝试。
     */
    @Override
    public void indexMemories() {
        for (MemorySemanticConfig config :
                configs.selectList(new QueryWrapper<MemorySemanticConfig>().eq("enabled", true))) {
            try {
                long offset = 0;
                boolean indexed = false;
                while (!indexed) {
                    List<MemoryEntry> page =
                            entries.selectList(
                                    new QueryWrapper<MemoryEntry>()
                                            .eq("library_id", config.id)
                                            .orderByDesc("id")
                                            .last("LIMIT " + offset + ",200"));
                    for (MemoryEntry item : page) {
                        MemoryDetail detail = details.selectById(item.id);
                        if (!active(detail)) continue;
                        MemoryVector existing = vectors.selectById(item.id);
                        if (valid(existing, item, config.embeddingModelId)) continue;
                        indexOne(config, item);
                        indexed = true;
                        break;
                    }
                    if (page.size() < 200) break;
                    offset += page.size();
                }
            } catch (Exception ignored) {
                /* 模型暂时不可用时保留词法召回，后续重试。 */
            }
        }
    }

    /**
     * 为单条记忆生成并保存向量；调用模型前后分别核对正文、有效状态和当前模型配置。
     * 若保存后发现记忆或配置已变化，删除该向量，避免旧内容进入后续排序。
     *
     * @param config 当前记忆库的语义索引配置
     * @param item 待建立向量索引的记忆条目
     * @throws Exception 向量模型调用或向量序列化失败时抛出
     */
    private void indexOne(MemorySemanticConfig config, MemoryEntry item) throws Exception {
        String hash = hash(item.content);
        List<Double> vector =
                models.embed(config.embeddingModelId, List.of(item.content), false).get(0);
        MemoryEntry current = entries.selectById(item.id);
        MemoryDetail detail = details.selectById(item.id);
        MemorySemanticConfig latest = configs.selectById(config.id);
        if (current == null
                || !active(detail)
                || !hash.equals(hash(current.content))
                || latest == null
                || !Boolean.TRUE.equals(latest.enabled)
                || !Objects.equals(latest.embeddingModelId, config.embeddingModelId)) return;
        MemoryVector stored = vectors.selectById(item.id);
        boolean create = stored == null;
        if (create) {
            stored = new MemoryVector();
            stored.id = item.id;
        }
        stored.modelId = config.embeddingModelId;
        stored.contentHash = hash;
        stored.dimension = vector.size();
        stored.vectorJson = json.writeValueAsString(vector);
        stored.updatedAt = LocalDateTime.now();
        if (create) vectors.insert(stored);
        else vectors.updateById(stored);
        current = entries.selectById(item.id);
        detail = details.selectById(item.id);
        latest = configs.selectById(config.id);
        if (current == null
                || !active(detail)
                || !hash.equals(hash(current.content))
                || latest == null
                || !Boolean.TRUE.equals(latest.enabled)
                || !Objects.equals(latest.embeddingModelId, config.embeddingModelId))
            vectors.deleteById(item.id);
    }

    /**
     * 判断记忆详情是否仍可参与索引；旧数据缺少详情时按可用处理。
     *
     * @param detail 可为空的记忆详情
     * @return 详情缺失，或状态为 ACTIVE 且未过期时为 true
     */
    private boolean active(MemoryDetail detail) {
        return detail == null
                || ("ACTIVE".equals(detail.status)
                        && (detail.expiresAt == null
                                || detail.expiresAt.isAfter(LocalDateTime.now())));
    }

    /**
     * 检查保存的向量是否使用当前模型且正文摘要仍与记忆内容一致。
     *
     * @param vector 可为空的已保存向量
     * @param item 当前记忆条目
     * @param modelId 当前向量模型配置标识
     * @return 向量存在且模型、内容均匹配时为 true
     */
    private boolean valid(MemoryVector vector, MemoryEntry item, long modelId) {
        return vector != null
                && Objects.equals(vector.modelId, modelId)
                && hash(item.content).equals(vector.contentHash);
    }

    /**
     * 计算记忆正文摘要，用于检测索引生成前后内容是否变化。
     *
     * @param text 当前记忆正文
     * @return SHA-256 十六进制摘要
     */
    private String hash(String text) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("无法生成记忆索引", error);
        }
    }

    /**
     * 计算查询向量与已保存向量的余弦相似度。
     * 维度不匹配、保存值不是数组或任一向量的范数为零时返回 -1。
     *
     * @param query 查询文本生成的向量
     * @param vector 保存的向量 JSON 数组
     * @return 余弦相似度；无法计算时为 -1
     */
    private double cosine(List<Double> query, JsonNode vector) {
        if (!vector.isArray() || vector.size() != query.size()) return -1.0;
        double dot = 0, qa = 0, va = 0;
        for (int i = 0; i < query.size(); i++) {
            double a = query.get(i);
            double b = vector.get(i).asDouble();
            dot += a * b;
            qa += a * a;
            va += b * b;
        }
        return qa == 0 || va == 0 ? -1.0 : dot / Math.sqrt(qa * va);
    }

    /**
     * 计算简单词法匹配分数：单字符检查是否包含，多字符统计相邻双字符在正文中的命中数。
     *
     * @param query 已由调用方准备的查询文本
     * @param content 待匹配的记忆正文
     * @return 非负整数命中分数
     */
    private int lexical(String query, String content) {
        String value = content.toLowerCase(Locale.ROOT);
        int score = 0;
        if (query.length() == 1) return value.contains(query) ? 1 : 0;
        for (int i = 0; i + 1 < query.length(); i++)
            if (value.contains(query.substring(i, i + 2))) score++;
        return score;
    }

    /**
     * 检查当前租户内的记忆库存在。
     *
     * @param id 记忆库标识
     */
    private void requireLibrary(long id) {
        if (libraries.selectById(id) == null) throw new IllegalArgumentException("记忆库不存在");
    }
}
