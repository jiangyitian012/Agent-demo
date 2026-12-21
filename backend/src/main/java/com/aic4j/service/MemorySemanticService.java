package com.aic4j.service;

import com.aic4j.entity.MemoryEntry;
import java.util.List;
import java.util.Map;

/** 记忆库语义配置、索引与隔离排序。 */
public interface MemorySemanticService {
    Map<String, Object> config(long libraryId);

    void saveConfig(long libraryId, Long embeddingModelId, boolean enabled);

    /** 显式配置记忆重排序模型；空值表示自动选择唯一可用模型。 */
    void saveConfig(long libraryId, Long embeddingModelId, Long rerankModelId, boolean enabled);

    List<MemoryEntry> rank(long libraryId, String query, List<MemoryEntry> candidates);

    List<MemoryEntry> rankForDebug(
            long libraryId, String query, List<MemoryEntry> candidates, Map<String, Object> trace);

    /** 可附带画像字段名称参与文本匹配，向量仍对应原始记忆内容。 */
    List<MemoryEntry> rankForDebug(
            long libraryId, String query, List<MemoryEntry> candidates,
            Map<String, Object> trace, Map<Long, String> fieldNames);

    void remove(long entryId);

    void removeLibrary(long libraryId);
}
