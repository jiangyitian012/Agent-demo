package com.aic4j.service;

/** 将接入方实体 ID 转换为本平台内部隔离标识。 */
public interface ExternalSubjectService {
    String scoped(long scopeId, String externalId);
    /** 只计算隔离标识，不创建映射，供迁移预览使用。 */
    String preview(long scopeId, String externalId);
}
