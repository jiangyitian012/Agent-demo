package com.aic4j.service;

import java.util.Map;

/** 原租户历史记忆的预览和逐项迁移。 */
public interface MemoryMigrationService {
    record Plan(Long sourceEntryId, Long targetTenantId, Long targetLibraryId, Long targetRuleId,
            Long accessKeyId, String externalId, String fingerprint) {}
    Map<String, Object> legacy(int page, int pageSize);
    Map<String, Object> targets(long tenantId);
    Map<String, Object> preview(Plan plan);
    Map<String, Object> migrate(Plan plan);
}
