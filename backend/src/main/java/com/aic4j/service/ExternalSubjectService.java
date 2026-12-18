package com.aic4j.service;

/** 将接入方实体 ID 转换为本平台内部隔离标识。 */
public interface ExternalSubjectService {
    String scoped(long scopeId, String externalId);
}
