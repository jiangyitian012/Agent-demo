package com.aic4j.service;

import com.aic4j.entity.MemoryEntry;
import java.util.List;
import java.util.Map;

/** 记忆库语义配置、索引与隔离排序。 */
public interface MemorySemanticService {
    /**
     * 读取记忆库的语义模型配置，并统计有效记忆中已有匹配向量的数量。
     *
     * @param libraryId 记忆库标识
     * @return 启用状态、向量与重排序模型、可索引条数和已索引条数
     */
    Map<String, Object> config(long libraryId);

    /**
     * 更新语义配置并保留已有的重排序模型选择；是否启用由另一重载处理。
     *
     * @param libraryId 记忆库标识
     * @param embeddingModelId 向量模型配置标识；启用时必填
     * @param enabled 是否启用语义索引
     */
    void saveConfig(long libraryId, Long embeddingModelId, boolean enabled);

    /**
     * 保存记忆库的向量与可选重排序模型；启用前校验模型类型。
     * 关闭语义索引时删除该库的向量副本和语义配置，原始记忆条目保留。
     *
     * @param libraryId 记忆库标识
     * @param embeddingModelId 向量模型配置标识；启用时必填
     * @param rerankModelId 可选的重排序模型配置标识
     * @param enabled 是否启用语义索引
     */
    void saveConfig(long libraryId, Long embeddingModelId, Long rerankModelId, boolean enabled);

    /**
     * 对已按实体范围过滤的长期记忆候选进行相关性排序。
     *
     * @param libraryId 当前记忆库标识
     * @param query 本轮检索问题
     * @param candidates 调用方已按权限、实体和状态筛选的记忆候选
     * @return 使用向量、文本和可用重排序模型处理后的候选列表
     */
    List<MemoryEntry> rank(long libraryId, String query, List<MemoryEntry> candidates);

    /**
     * 对记忆候选排序，并在 trace 非空时记录实际使用的模式、分数和降级原因。
     *
     * @param libraryId 当前记忆库标识
     * @param query 本轮检索问题
     * @param candidates 已限定实体和有效状态的记忆候选
     * @param trace 可选的调试信息输出映射
     * @return 排序并按相关性筛选的记忆条目
     */
    List<MemoryEntry> rankForDebug(
            long libraryId, String query, List<MemoryEntry> candidates, Map<String, Object> trace);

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
    List<MemoryEntry> rankForDebug(
            long libraryId, String query, List<MemoryEntry> candidates,
            Map<String, Object> trace, Map<Long, String> fieldNames);

    /**
     * 删除单条记忆的可重建向量副本，不删除记忆正文。
     *
     * @param entryId 记忆条目标识
     */
    void remove(long entryId);

    /**
     * 删除指定记忆库的向量副本及语义配置，不删除原始记忆条目。
     *
     * @param libraryId 记忆库标识
     */
    void removeLibrary(long libraryId);

    /** 补齐当前租户的长期记忆向量，供语义召回使用。 */
    void indexMemories();
}
