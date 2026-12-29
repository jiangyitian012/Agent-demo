package com.aic4j.service;

import java.util.Map;

/** 第三方服务端签发用户身份令牌，业务接口只信任令牌身份。 */
public interface UserTokenService {
    /**
     * 不可变数据记录，承载身份相关字段。
     */
    record Identity(long agentId, long scopeId, String subjectId, String externalId, String tokenId, long accessKeyId) {}

    /**
     * 判断用户令牌服务操作是否满足当前处理条件。
     * @param authorization 调用方身份凭证。
     * @param agentId 智能体标识。
     * @param userId 长期记忆实体标识。
     * @param expiresInSeconds expires在Seconds数值。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> issue(String authorization, long agentId, String userId, Integer expiresInSeconds);

    /**
     * 校验用户令牌服务操作并确认是否满足约束。
     * @param authorization 调用方身份凭证。
     * @param agentId 智能体标识。
     * @return 返回本次处理得到的用户令牌服务操作对象或结果。
     */
    Identity authenticate(String authorization, long agentId);

    /**
     * 删除或清理用户令牌服务操作。
     * @param authorization 调用方身份凭证。
     * @param agentId 智能体标识。
     */
    void revoke(String authorization, long agentId);
}
