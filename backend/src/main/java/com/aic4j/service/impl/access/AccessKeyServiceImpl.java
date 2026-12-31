package com.aic4j.service.impl.access;

import com.aic4j.entity.AccessKey;
import com.aic4j.entity.AccessKeyScope;
import com.aic4j.mapper.AccessKeyMapper;
import com.aic4j.mapper.AccessKeyScopeMapper;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.TenantMapper;
import com.aic4j.entity.Tenant;
import com.aic4j.security.TenantContext;
import com.aic4j.service.AccessKeyService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理第三方智能体接入凭据，维护凭据与接入方实体命名空间的关系。
 * 创建或轮换时仅向调用方展示一次令牌，服务端保存令牌摘要及展示前缀。
 */
@Service
public class AccessKeyServiceImpl implements AccessKeyService {
    private final AccessKeyMapper keys;
    private final AgentMapper agents;
    private final AccessKeyScopeMapper scopes;
    private final TenantMapper tenants;
    private final AccessRateLimiter rateLimiter;
    private final SecureRandom random = new SecureRandom();

    /**
     * 注入接入凭据、智能体、接入命名空间和租户数据访问接口。
     * @param keys 第三方接入凭据表，仅保存令牌哈希和展示前缀对应的数据访问接口。
     * @param agents 智能体配置表，保存模型、提示词、知识库和记忆库绑定对应的数据访问接口。
     * @param scopes 接入凭据与接入方命名空间映射表对应的数据访问接口。
     * @param rateLimiter 第三方凭据和租户共用的请求频率校验器
     * @param tenants 租户主数据，停用时保留原有数据对应的数据访问接口。
     */
    public AccessKeyServiceImpl(AccessKeyMapper keys, AgentMapper agents, AccessKeyScopeMapper scopes, TenantMapper tenants, AccessRateLimiter rateLimiter) {
        this.keys = keys;
        this.agents = agents;
        this.scopes = scopes;
        this.tenants = tenants;
        this.rateLimiter = rateLimiter;
    }

    /**
     * 查询当前租户的接入凭据，按标识倒序返回，不返回令牌明文或摘要。
     *
     * @return 名称、绑定智能体、展示前缀、接入范围及启用状态列表
     */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (AccessKey item : keys.selectList(new QueryWrapper<AccessKey>().orderByDesc("id")))
            result.add(view(item));
        return result;
    }

    /**
     * 为指定智能体创建新的接入凭据，并使用独立的接入方命名空间。
     *
     * @param name 接入凭据的展示名称
     * @param agentId 当前租户内的智能体标识
     * @return 凭据视图和仅在创建时返回的 token 明文
     */
    @Transactional
    public Map<String, Object> create(String name, long agentId) {
        return create(name, agentId, null);
    }

    /**
     * 创建接入凭据，可选择与已有启用凭据共享接入方命名空间。
     * 随机生成令牌，仅保存摘要和展示前缀；共享范围用于同一接入方在多个凭据间复用实体映射。
     *
     * @param name 接入凭据的展示名称
     * @param agentId 当前租户内绑定的智能体标识
     * @param scopeKeyId 可选的已有凭据标识；null 表示创建独立范围
     * @return 凭据视图和仅在创建时返回的 token 明文
     */
    @Transactional
    public Map<String, Object> create(String name, long agentId, Long scopeKeyId) {
        if (name == null || name.isBlank() || name.length() > 120)
            throw new IllegalArgumentException("接入名称不能为空且不能超过 120 字符");
        if (agents.selectById(agentId) == null) throw new IllegalArgumentException("智能体不存在");
        Long existingScope = null;
        if (scopeKeyId != null) {
            AccessKey source = keys.selectById(scopeKeyId);
            if (source == null || !Boolean.TRUE.equals(source.enabled)) throw new IllegalArgumentException("共享的接入凭据不存在或已停用");
            existingScope = scopeOf(source.id);
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = "aic4j_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        AccessKey item = new AccessKey();
        item.name = name.trim();
        item.tenantId = TenantContext.require();
        item.agentId = agentId;
        item.tokenHash = hash(token);
        item.prefix = token.substring(0, 14);
        item.enabled = true;
        item.createdAt = LocalDateTime.now();
        keys.insert(item);
        AccessKeyScope relation = new AccessKeyScope(); relation.id = item.id;
        relation.scopeId = existingScope == null ? item.id : existingScope; scopes.insert(relation);
        Map<String, Object> result = new LinkedHashMap<String, Object>(view(item));
        result.put("token", token);
        return result;
    }

    /**
     * 锁定并停用指定接入凭据，保留记录及其既有命名空间。
     *
     * @param id 要停用的接入凭据标识
     */
    @Transactional
    public void revoke(long id) {
        AccessKey item = keys.selectOne(new QueryWrapper<AccessKey>().eq("id", id).last("FOR UPDATE"));
        if (item == null) throw new IllegalArgumentException("接入凭据不存在");
        item.enabled = false;
        keys.updateById(item);
    }

    /**
     * 认证第三方凭据和目标智能体，返回该凭据对应的接入方命名空间标识。
     *
     * @param authorization Bearer 格式的接入令牌
     * @param agentId 目标智能体标识
     * @return 接入方命名空间标识
     */
    public long authenticate(String authorization, long agentId) {
        return authenticateCredential(authorization, agentId).scopeId();
    }

    /**
     * 通过令牌摘要查找启用凭据，校验目标智能体和租户状态，再设置当前线程租户上下文。
     * 随后在该租户范围内确认智能体仍存在，返回凭据及接入方命名空间信息。
     *
     * @param authorization Bearer 格式的接入令牌
     * @param agentId 请求调用的智能体标识
     * @return 已认证凭据的标识、租户、命名空间及令牌摘要
     * @throws SecurityException 凭据无效、租户不可用或智能体不匹配时抛出
     */
    public Credential authenticateCredential(String authorization, long agentId) {
        if (authorization == null || !authorization.startsWith("Bearer "))
            throw new SecurityException("接入凭据无效");
        String token = authorization.substring(7);
        if (!token.startsWith("aic4j_") || token.length() > 200)
            throw new SecurityException("接入凭据无效");
        AccessKey item = keys.selectForAuthentication(hash(token));
        if (item == null || !Objects.equals(item.agentId, agentId))
            throw new SecurityException("接入凭据无效或无权调用此智能体");
        // 第三方只能绑定业务租户，平台账号不持有业务资源。
        if (item.tenantId == null || item.tenantId <= 0) throw new SecurityException("接入凭据归属无效");
        Tenant tenant = tenants.selectById(item.tenantId);
        if (tenant == null || !Boolean.TRUE.equals(tenant.enabled)) throw new SecurityException("接入租户不可用");
        TenantContext.set(item.tenantId);
        if (agents.selectById(agentId) == null) throw new SecurityException("接入凭据无权调用此智能体");
        // 用户令牌签发、兼容 API 等使用原始凭据的请求均在这里计数一次。
        rateLimiter.acquire(item.id);
        return new Credential(item.id, item.tenantId, scopeOf(item.id), item.tokenHash);
    }

    /**
     * 锁定启用的凭据并原位轮换随机令牌，保留凭据标识、接入范围和历史实体映射。
     *
     * @param id 待轮换的接入凭据标识
     * @return 更新后的凭据视图及仅本次返回的新 token 明文
     */
    @Transactional
    public Map<String, Object> rotate(long id) {
        AccessKey item = keys.selectOne(new QueryWrapper<AccessKey>().eq("id", id).last("FOR UPDATE"));
        if (item == null || !Boolean.TRUE.equals(item.enabled)) throw new IllegalArgumentException("凭据不存在或已停用");
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        String token = "aic4j_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        item.tokenHash = hash(token); item.prefix = token.substring(0, 14);
        keys.updateById(item);
        Map<String, Object> result = new LinkedHashMap<String, Object>(view(item)); result.put("token", token); return result;
    }

    /**
     * 计算接入令牌摘要，用于保存和后续身份匹配。
     *
     * @param token 完整接入令牌
     * @return SHA-256 十六进制摘要
     */
    private String hash(String token) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("无法验证接入凭据", error);
        }
    }

    /**
     * 查询凭据所属接入方命名空间；旧数据没有关联记录时使用凭据自身标识。
     *
     * @param keyId 接入凭据标识
     * @return 接入方命名空间标识
     */
    private long scopeOf(long keyId) {
        AccessKeyScope scope = scopes.selectById(keyId);
        return scope == null ? keyId : scope.scopeId;
    }

    /**
     * 组装不含令牌明文和摘要的凭据展示信息。
     *
     * @param item 接入凭据实体
     * @return 凭据标识、展示前缀、绑定智能体、接入范围和状态等字段
     */
    private Map<String, Object> view(AccessKey item) {
        return Map.of(
                "id",
                item.id,
                "name",
                item.name,
                "agentId",
                item.agentId,
                "prefix",
                item.prefix,
                "scopeId",
                scopeOf(item.id),
                "enabled",
                item.enabled,
                "createdAt",
                item.createdAt);
    }
}
