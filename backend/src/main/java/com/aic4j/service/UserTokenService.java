package com.aic4j.service;

import java.util.Map;

/** 第三方服务端签发用户身份令牌，业务接口只信任令牌身份。 */
public interface UserTokenService {
    record Identity(long agentId, long scopeId, String subjectId, String externalId, String tokenId, long accessKeyId) {}

    Map<String, Object> issue(String authorization, long agentId, String userId, Integer expiresInSeconds);

    Identity authenticate(String authorization, long agentId);

    void revoke(String authorization, long agentId);
}
