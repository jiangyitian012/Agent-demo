package com.aic4j.service.impl;

import com.aic4j.entity.AccessKey;
import com.aic4j.mapper.AccessKeyMapper;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.service.AccessKeyService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.stereotype.Service;

/** 生成一次性展示的随机令牌，服务端只存储不可逆哈希。 */
@Service
public class AccessKeyServiceImpl implements AccessKeyService {
    private final AccessKeyMapper keys;
    private final AgentMapper agents;
    private final SecureRandom random = new SecureRandom();

    public AccessKeyServiceImpl(AccessKeyMapper keys, AgentMapper agents) {
        this.keys = keys;
        this.agents = agents;
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (AccessKey item : keys.selectList(new QueryWrapper<AccessKey>().orderByDesc("id")))
            result.add(view(item));
        return result;
    }

    public Map<String, Object> create(String name, long agentId) {
        if (name == null || name.isBlank() || name.length() > 120)
            throw new IllegalArgumentException("接入名称不能为空且不能超过 120 字符");
        if (agents.selectById(agentId) == null) throw new IllegalArgumentException("智能体不存在");
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = "aic4j_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        AccessKey item = new AccessKey();
        item.name = name.trim();
        item.agentId = agentId;
        item.tokenHash = hash(token);
        item.prefix = token.substring(0, 14);
        item.enabled = true;
        item.createdAt = LocalDateTime.now();
        keys.insert(item);
        Map<String, Object> result = new LinkedHashMap<String, Object>(view(item));
        result.put("token", token);
        return result;
    }

    public void revoke(long id) {
        AccessKey item = keys.selectById(id);
        if (item == null) throw new IllegalArgumentException("接入凭据不存在");
        item.enabled = false;
        keys.updateById(item);
    }

    public void authenticate(String authorization, long agentId) {
        if (authorization == null || !authorization.startsWith("Bearer "))
            throw new SecurityException("接入凭据无效");
        String token = authorization.substring(7);
        if (!token.startsWith("aic4j_") || token.length() > 200)
            throw new SecurityException("接入凭据无效");
        AccessKey item =
                keys.selectOne(
                        new QueryWrapper<AccessKey>()
                                .eq("token_hash", hash(token))
                                .eq("enabled", true));
        if (item == null || !Objects.equals(item.agentId, agentId))
            throw new SecurityException("接入凭据无效或无权调用此智能体");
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
                "enabled",
                item.enabled,
                "createdAt",
                item.createdAt);
    }
}
