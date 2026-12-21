package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 管理第三方调用凭据。 */
public interface AccessKeyService {
    /** 已认证的第三方服务端凭据及其命名空间。 */
    record Credential(long keyId, long tenantId, long scopeId, String tokenHash) {}
    List<Map<String, Object>> list();

    Map<String, Object> create(String name, long agentId);

    Map<String, Object> create(String name, long agentId, Long scopeKeyId);

    void revoke(long id);

    long authenticate(String authorization, long agentId);

    Credential authenticateCredential(String authorization, long agentId);

    Map<String, Object> rotate(long id);
}
