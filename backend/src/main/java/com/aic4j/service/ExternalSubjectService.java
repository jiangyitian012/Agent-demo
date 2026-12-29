package com.aic4j.service;

/** 将接入方实体 ID 转换为本平台内部隔离标识。 */
public interface ExternalSubjectService {
    /**
     * 处理限定范围相关数据，并返回处理结果。
     * @param scopeId 范围标识数值。
     * @param externalId 外部标识文本值。
     * @return 返回处理后的限定范围文本或标识。
     */
    String scoped(long scopeId, String externalId);
    /** 只计算隔离标识，不创建映射，供迁移预览使用。
     * @param scopeId 范围标识数值。
     * @param externalId 外部标识文本值。
     * @return 返回处理后的外部主体服务操作文本或标识。
     */
    String preview(long scopeId, String externalId);
}
