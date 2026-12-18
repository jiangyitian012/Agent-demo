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
    private final RetrievalModelService models;
    private final ObjectMapper json;
    @Value("${app.memory.min-semantic-score:0.30}")
    private double minSemanticScore = 0.30;

    public MemorySemanticServiceImpl(
            MemorySemanticConfigMapper configs,
            MemoryVectorMapper vectors,
            MemoryLibraryMapper libraries,
            MemoryEntryMapper entries,
            MemoryDetailMapper details,
            RetrievalModelService models,
            ObjectMapper json) {
        this.configs = configs;
        this.vectors = vectors;
        this.libraries = libraries;
        this.entries = entries;
        this.details = details;
        this.models = models;
        this.json = json;
    }

    public Map<String, Object> config(long libraryId) {
        requireLibrary(libraryId);
        MemorySemanticConfig config = configs.selectById(libraryId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("enabled", config != null && Boolean.TRUE.equals(config.enabled));
        result.put("embeddingModelId", config == null ? null : config.embeddingModelId);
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
        requireLibrary(libraryId);
        if (!enabled) {
            removeLibrary(libraryId);
            return;
        }
        if (modelId == null) throw new IllegalArgumentException("请选择向量模型");
        models.require(modelId, "EMBEDDING");
        MemorySemanticConfig config = configs.selectById(libraryId);
        if (config == null) {
            config = new MemorySemanticConfig();
            config.id = libraryId;
            config.embeddingModelId = modelId;
            config.enabled = true;
            config.updatedAt = LocalDateTime.now();
            configs.insert(config);
        } else {
            config.embeddingModelId = modelId;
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
            trace.put("semanticScores", new LinkedHashMap<Long, Double>(scores));
        }
        final String normalized = query.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        boolean broad = normalized.matches("(?s).*(记得我|了解我|知道我|我的信息|我的记忆|记住了什么|记住.*什么).*");
        double threshold = Math.max(-1.0, Math.min(1.0, minSemanticScore));
        Iterator<MemoryEntry> iterator = result.iterator();
        while (iterator.hasNext()) {
            MemoryEntry item = iterator.next();
            Double semantic = scores.get(item.id);
            if (!broad && lexical(normalized, item.content) == 0 && (semantic == null || semantic < threshold)) iterator.remove();
        }
        if (trace != null) { trace.put("minSemanticScore", threshold); trace.put("matchedCount", result.size()); }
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
                                        lexical(normalized, second.content),
                                        lexical(normalized, first.content));
                        return lexical != 0 ? lexical : Long.compare(second.id, first.id);
                    }
                });
        return result;
    }

    /** 每次只处理少量条目，失败后保留原记忆并在下一轮重试。 */
    @Scheduled(fixedDelay = 12000)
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
