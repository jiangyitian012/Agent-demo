package com.aic4j.service.impl;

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
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** MySQL 保存可重建的记忆向量，检索前先限定当前库和实体。 */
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

    @Transactional
    public void saveConfig(long libraryId, Long modelId, boolean enabled) {
        MemorySemanticConfig previous = configs.selectById(libraryId);
        saveConfig(libraryId, modelId, previous == null ? null : previous.rerankModelId, enabled);
    }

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

    public void remove(long entryId) {
        vectors.deleteById(entryId);
    }

    public void removeLibrary(long libraryId) {
        for (MemoryEntry item :
                entries.selectList(new QueryWrapper<MemoryEntry>().eq("library_id", libraryId)))
            vectors.deleteById(item.id);
        configs.deleteById(libraryId);
    }

    public List<MemoryEntry> rank(long libraryId, String query, List<MemoryEntry> candidates) {
        return rankForDebug(libraryId, query, candidates, null);
    }

    /** 调试信息记录实际排序模式，不改变原来的召回与降级结果。 */
    public List<MemoryEntry> rankForDebug(
            long libraryId, String query, List<MemoryEntry> candidates, Map<String, Object> trace) {
        return rankForDebug(libraryId, query, candidates, trace, Map.of());
    }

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
                new Comparator<MemoryEntry>() {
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
                ? MemoryRelevance.cutoff(shortlistedScores, minSemanticScore, 0.10)
                : MemoryRelevance.cutoff(rerankScores.values(), minRerankScore, rerankRelativeGap);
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
            Collections.sort(result, new Comparator<MemoryEntry>() {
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

    /** 未指定时只在当前租户恰有一个重排序模型时自动选用。 */
    private Long rerankModel(MemorySemanticConfig config) {
        if (config.rerankModelId != null) return config.rerankModelId;
        List<RetrievalModel> available = retrievalModels.selectList(new QueryWrapper<RetrievalModel>()
                .select("id", "model_type").eq("model_type", "RERANK").orderByAsc("id").last("LIMIT 2"));
        return available.size() == 1 ? available.get(0).id : null;
    }

    /** 每次只处理少量条目，失败后保留原记忆并在下一轮重试。 */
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

    private boolean active(MemoryDetail detail) {
        return detail == null
                || ("ACTIVE".equals(detail.status)
                        && (detail.expiresAt == null
                                || detail.expiresAt.isAfter(LocalDateTime.now())));
    }

    private boolean valid(MemoryVector vector, MemoryEntry item, long modelId) {
        return vector != null
                && Objects.equals(vector.modelId, modelId)
                && hash(item.content).equals(vector.contentHash);
    }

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

    private int lexical(String query, String content) {
        String value = content.toLowerCase(Locale.ROOT);
        int score = 0;
        if (query.length() == 1) return value.contains(query) ? 1 : 0;
        for (int i = 0; i + 1 < query.length(); i++)
            if (value.contains(query.substring(i, i + 2))) score++;
        return score;
    }

    private void requireLibrary(long id) {
        if (libraries.selectById(id) == null) throw new IllegalArgumentException("记忆库不存在");
    }
}
