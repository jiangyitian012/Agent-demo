package com.aic4j.service.impl.knowledge;

import com.aic4j.entity.KnowledgeSettings;
import com.aic4j.mapper.KnowledgeSettingsMapper;
import java.time.LocalDateTime;

/** 集中管理存量知识库缺失配置时的兼容行为，调试路径只能计算默认值。 */
final class KnowledgeSettingsStore {
    private final KnowledgeSettingsMapper settings;

    /** @param settings 当前租户的知识库配置表 */
    KnowledgeSettingsStore(KnowledgeSettingsMapper settings) {
        this.settings = settings;
    }

    /**
     * 读取知识库配置；旧库缺少配置时补建默认配置。
     *
     * @param id 知识库标识
     * @return 已有或补建的知识库配置
     */
    KnowledgeSettings load(long id) {
        return load(id, true);
    }

    /**
     * 读取知识库配置；配置不存在时构建默认值，并按 create 决定是否写入数据库。
     *
     * @param id 知识库标识
     * @param create 是否保存为旧库补建的默认配置
     * @return 已有配置或默认配置对象
     */
    KnowledgeSettings load(long id, boolean create) {
        KnowledgeSettings item = settings.selectById(id);
        if (item != null) {
            return item;
        }
        item = new KnowledgeSettings();
        item.id = id;
        item.knowledgeCode = "legacy_" + id;
        item.businessScope = "AGENT";
        item.chunkStrategy = "AUTO";
        item.status = "ACTIVE";
        item.createdAt = LocalDateTime.now();
        item.updatedAt = item.createdAt;
        if (create) {
            settings.insert(item);
        }
        return item;
    }
}
