package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 管理第三方调用凭据。 */
public interface AccessKeyService {
    /**
     * 已认证的第三方服务端凭据及其命名空间。
     *
     * @param keyId 接入凭据标识
     * @param tenantId 所属租户标识
     * @param scopeId 第三方接入方命名空间标识
     * @param tokenHash 认证使用的令牌摘要
     */
    record Credential(long keyId, long tenantId, long scopeId, String tokenHash) {}
    /**
     * 查询当前租户的接入凭据，按标识倒序返回，不返回令牌明文或摘要。
     *
     * @return 名称、绑定智能体、展示前缀、接入范围及启用状态列表
     */
    List<Map<String, Object>> list();

    /**
     * 为指定智能体创建新的接入凭据，并使用独立的接入方命名空间。
     *
     * @param name 接入凭据的展示名称
     * @param agentId 当前租户内的智能体标识
     * @return 凭据视图和仅在创建时返回的 token 明文
     */
    Map<String, Object> create(String name, long agentId);

    /**
     * 创建接入凭据，可选择与已有启用凭据共享接入方命名空间。
     * 随机生成令牌，仅保存摘要和展示前缀；共享范围用于同一接入方在多个凭据间复用实体映射。
     *
     * @param name 接入凭据的展示名称
     * @param agentId 当前租户内绑定的智能体标识
     * @param scopeKeyId 可选的已有凭据标识；null 表示创建独立范围
     * @return 凭据视图和仅在创建时返回的 token 明文
     */
    Map<String, Object> create(String name, long agentId, Long scopeKeyId);

    /**
     * 锁定并停用指定接入凭据，保留记录及其既有命名空间。
     *
     * @param id 要停用的接入凭据标识
     */
    void revoke(long id);

    /**
     * 认证第三方凭据和目标智能体，返回该凭据对应的接入方命名空间标识。
     *
     * @param authorization Bearer 格式的接入令牌
     * @param agentId 目标智能体标识
     * @return 接入方命名空间标识
     */
    long authenticate(String authorization, long agentId);

    /**
     * 通过令牌摘要查找启用凭据，校验目标智能体和租户状态，再设置当前线程租户上下文。
     * 随后在该租户范围内确认智能体仍存在，返回凭据及接入方命名空间信息。
     *
     * @param authorization Bearer 格式的接入令牌
     * @param agentId 请求调用的智能体标识
     * @return 已认证凭据的标识、租户、命名空间及令牌摘要
     * @throws SecurityException 凭据无效、租户不可用或智能体不匹配时抛出
     */
    Credential authenticateCredential(String authorization, long agentId);

    /**
     * 锁定启用的凭据并原位轮换随机令牌，保留凭据标识、接入范围和历史实体映射。
     *
     * @param id 待轮换的接入凭据标识
     * @return 更新后的凭据视图及仅本次返回的新 token 明文
     */
    Map<String, Object> rotate(long id);
}
