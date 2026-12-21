package com.aic4j.service.impl;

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

/** 生成一次性展示的随机令牌，服务端只存储不可逆哈希。 */
@Service
public class AccessKeyServiceImpl implements AccessKeyService {
    private final AccessKeyMapper keys;
    private final AgentMapper agents;
    private final AccessKeyScopeMapper scopes;
    private final TenantMapper tenants;
    private final SecureRandom random = new SecureRandom();

    public AccessKeyServiceImpl(AccessKeyMapper keys, AgentMapper agents, AccessKeyScopeMapper scopes, TenantMapper tenants) {
        this.keys = keys;
        this.agents = agents;
        this.scopes = scopes;
        this.tenants = tenants;
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (AccessKey item : keys.selectList(new QueryWrapper<AccessKey>().orderByDesc("id")))
            result.add(view(item));
        return result;
    }

    @Transactional
    public Map<String, Object> create(String name, long agentId) {
        return create(name, agentId, null);
    }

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

    @Transactional
    public void revoke(long id) {
        AccessKey item = keys.selectOne(new QueryWrapper<AccessKey>().eq("id", id).last("FOR UPDATE"));
        if (item == null) throw new IllegalArgumentException("接入凭据不存在");
        item.enabled = false;
        keys.updateById(item);
    }

    public long authenticate(String authorization, long agentId) {
        return authenticateCredential(authorization, agentId).scopeId();
    }

    public Credential authenticateCredential(String authorization, long agentId) {
        if (authorization == null || !authorization.startsWith("Bearer "))
            throw new SecurityException("接入凭据无效");
        String token = authorization.substring(7);
        if (!token.startsWith("aic4j_") || token.length() > 200)
            throw new SecurityException("接入凭据无效");
        AccessKey item = keys.selectForAuthentication(hash(token));
        if (item == null || !Objects.equals(item.agentId, agentId))
            throw new SecurityException("接入凭据无效或无权调用此智能体");
        if (item.tenantId == null || item.tenantId < 0) throw new SecurityException("接入凭据归属无效");
        if (item.tenantId != 0) {
            Tenant tenant = tenants.selectById(item.tenantId);
            if (tenant == null || !Boolean.TRUE.equals(tenant.enabled)) throw new SecurityException("接入租户不可用");
        }
        TenantContext.set(item.tenantId);
        if (agents.selectById(agentId) == null) throw new SecurityException("接入凭据无权调用此智能体");
        return new Credential(item.id, item.tenantId, scopeOf(item.id), item.tokenHash);
    }

    /** 原位轮换令牌，保留接入方身份和历史实体映射。 */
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

    private long scopeOf(long keyId) {
        AccessKeyScope scope = scopes.selectById(keyId);
        return scope == null ? keyId : scope.scopeId;
    }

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
