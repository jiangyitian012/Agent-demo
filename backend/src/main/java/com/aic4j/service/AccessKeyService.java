package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 管理第三方调用凭据。 */
public interface AccessKeyService {
    List<Map<String, Object>> list();

    Map<String, Object> create(String name, long agentId);

    Map<String, Object> create(String name, long agentId, Long scopeKeyId);

    void revoke(long id);

    long authenticate(String authorization, long agentId);

    Map<String, Object> rotate(long id);
}
