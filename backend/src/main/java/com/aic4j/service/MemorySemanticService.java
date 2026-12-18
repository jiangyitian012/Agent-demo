package com.aic4j.service;

import com.aic4j.entity.MemoryEntry;
import java.util.List;
import java.util.Map;

/** 记忆库语义配置、索引与隔离排序。 */
public interface MemorySemanticService {
    Map<String, Object> config(long libraryId);

    void saveConfig(long libraryId, Long embeddingModelId, boolean enabled);

    List<MemoryEntry> rank(long libraryId, String query, List<MemoryEntry> candidates);

    List<MemoryEntry> rankForDebug(
            long libraryId, String query, List<MemoryEntry> candidates, Map<String, Object> trace);

    void remove(long entryId);

    void removeLibrary(long libraryId);
}
