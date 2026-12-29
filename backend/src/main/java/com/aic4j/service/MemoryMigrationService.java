package com.aic4j.service;

import java.util.Map;

/** 原租户历史记忆的预览和逐项迁移。 */
public interface MemoryMigrationService {
    /**
     * 人工核对后提交的单条历史记忆迁移计划。
     *
     * @param sourceEntryId 原租户中的历史记忆条目标识
     * @param targetTenantId 目标租户标识
     * @param targetLibraryId 目标记忆库标识
     * @param targetRuleId 目标记忆规则标识
     * @param accessKeyId 目标第三方接入凭据标识
     * @param externalId 目标第三方的外部实体标识
     * @param fingerprint 预览时生成、提交时复核的来源指纹
     */
    record Plan(Long sourceEntryId, Long targetTenantId, Long targetLibraryId, Long targetRuleId,
            Long accessKeyId, String externalId, String fingerprint) {}
    /**
     * 分页查询历史租户中尚未归入第三方实体命名空间的记忆，供平台管理员核对。
     * 查询期间切换到历史租户，结束后恢复平台上下文。
     *
     * @param page 页码，下限为 1
     * @param pageSize 每页数量，限制在 1～100
     * @return 原始实体、记忆内容、所属规则及分页信息
     */
    Map<String, Object> legacy(int page, int pageSize);
    /**
     * 查询目标租户可用于人工核对的记忆库、规则和已启用第三方接入凭据。
     *
     * @param tenantId 目标租户标识
     * @return 目标租户的记忆库及其规则、有效接入凭据及其智能体信息
     */
    Map<String, Object> targets(long tenantId);
    /**
     * 预览一条历史记忆的迁移目标、内容和历史数量，并计算来源指纹供确认时复核。
     * 若该目标尚未迁移，还会先检查冲突；本方法不复制或删除记忆。
     *
     * @param plan 包含来源条目、目标租户、库、规则、接入凭据及实体标识的迁移计划
     * @return 来源和目标摘要、历史数量、fingerprint 及是否已迁移标记
     */
    Map<String, Object> preview(Plan plan);
    /**
     * 按已预览计划复制一条历史记忆至目标租户，并在事务中保存详情、历史和迁移审计。
     * 提交时重新读取并比较来源指纹；同一来源与目标已迁移时返回已有记录，避免重复复制。
     *
     * @param plan 包含预览指纹以及已核对目标信息的迁移计划
     * @return 目标条目标识、是否已迁移和新建时的迁移记录标识
     * @throws IllegalArgumentException 尚未预览、来源内容变化或目标不符合要求时抛出
     */
    Map<String, Object> migrate(Plan plan);
}
