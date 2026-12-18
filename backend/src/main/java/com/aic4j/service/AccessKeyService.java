package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 管理第三方调用凭据。 */
public interface AccessKeyService {
    List<Map<String, Object>> list();

    Map<String, Object> create(String name, long agentId);

    void revoke(long id);

    void authenticate(String authorization, long agentId);
}
