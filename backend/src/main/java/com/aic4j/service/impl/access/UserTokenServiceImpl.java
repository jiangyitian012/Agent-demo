package com.aic4j.service.impl.access;

import com.aic4j.service.impl.memory.MemoryEntityId;

import com.aic4j.entity.AccessKey;
import com.aic4j.entity.AccessKeyScope;
import com.aic4j.entity.ExternalSubject;
import com.aic4j.entity.Tenant;
import com.aic4j.entity.UserToken;
import com.aic4j.mapper.AccessKeyMapper;
import com.aic4j.mapper.AccessKeyScopeMapper;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.ExternalSubjectMapper;
import com.aic4j.mapper.TenantMapper;
import com.aic4j.mapper.UserTokenMapper;
import com.aic4j.security.TenantContext;
import com.aic4j.service.AccessKeyService;
import com.aic4j.service.ExternalSubjectService;
import com.aic4j.service.UserTokenService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 短期令牌绑定第三方凭据、智能体和实体；不会信任客户端请求中的身份。 */
@Service
public class UserTokenServiceImpl implements UserTokenService {
    private final UserTokenMapper tokens;
    private final AccessKeyService keys;
    private final AccessKeyMapper keyMapper;
    private final AccessKeyScopeMapper scopes;
    private final ExternalSubjectService subjects;
    private final ExternalSubjectMapper subjectMapper;
    private final AgentMapper agents;
    private final TenantMapper tenants;
    private final AccessRateLimiter rateLimiter;
    private final SecureRandom random = new SecureRandom();

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param tokens 第三方用户短期访问令牌对应的数据访问接口。
     * @param keys 第三方接入凭据管理服务。
     * @param keyMapper 第三方接入凭据表，仅保存令牌哈希和展示前缀对应的数据访问接口。
     * @param scopes 接入凭据与接入方命名空间映射表对应的数据访问接口。
     * @param subjects 第三方实体命名空间管理服务。
     * @param subjectMapper 第三方实体隔离映射表对应的数据访问接口。
     * @param agents 智能体配置表，保存模型、提示词、知识库和记忆库绑定对应的数据访问接口。
     * @param rateLimiter 第三方凭据和租户共用的请求频率校验器
     * @param tenants 租户主数据，停用时保留原有数据对应的数据访问接口。
     */
    public UserTokenServiceImpl(UserTokenMapper tokens, AccessKeyService keys, AccessKeyMapper keyMapper,
            AccessKeyScopeMapper scopes, ExternalSubjectService subjects, ExternalSubjectMapper subjectMapper,
            AgentMapper agents, TenantMapper tenants, AccessRateLimiter rateLimiter) {
        this.tokens = tokens; this.keys = keys; this.keyMapper = keyMapper; this.scopes = scopes;
        this.subjects = subjects; this.subjectMapper = subjectMapper; this.agents = agents; this.tenants = tenants;
        this.rateLimiter = rateLimiter;
    }

    /**
     * 判断用户令牌服务Impl操作是否满足当前处理条件。
     * @param authorization 调用方身份凭证。
     * @param agentId 智能体标识。
     * @param userId 长期记忆实体标识。
     * @param expiresInSeconds expires在Seconds数值。
     * @return 返回本次操作生成的结果字段映射。
     */
    @Transactional
    public Map<String, Object> issue(String authorization, long agentId, String userId, Integer expiresInSeconds) {
        AccessKeyService.Credential credential = keys.authenticateCredential(authorization, agentId);
        String externalId = MemoryEntityId.require(userId);
        int ttl = expiresInSeconds == null ? 900 : expiresInSeconds;
        if (ttl < 60 || ttl > 3600) throw new IllegalArgumentException("令牌有效期须在 60 至 3600 秒之间");
        String subject = subjects.scoped(credential.scopeId(), externalId);
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        String secret = "aic4ju_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        UserToken token = new UserToken();
        token.id = hash(secret); token.tenantId = credential.tenantId(); token.accessKeyId = credential.keyId();
        token.accessKeyHash = credential.tokenHash(); token.agentId = agentId; token.scopeId = credential.scopeId();
        token.subjectId = subject; token.createdAt = LocalDateTime.now(ZoneOffset.UTC);
        token.expiresAt = token.createdAt.plusSeconds(ttl); token.revoked = false;
        tokens.insert(token);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("accessToken", secret); result.put("tokenType", "Bearer");
        result.put("expiresIn", ttl); result.put("expiresAt", token.expiresAt.toString() + "Z");
        result.put("userId", externalId); result.put("agentId", agentId);
        return result;
    }

    /**
     * 校验终端用户身份并消耗签发凭据的一次额度。
     * @param authorization 原始用户令牌
     * @param agentId 当前请求的智能体编号
     * @return 绑定租户、终端用户、接入凭据和记忆命名空间的可信身份
     */
    public Identity authenticate(String authorization, long agentId) {
        Identity identity = verify(authorization, agentId);
        rateLimiter.acquire(identity.accessKeyId());
        return identity;
    }

    /**
     * 从令牌摘要查询签发记录，依次校验有效期、原始凭据、租户、智能体及用户映射。
     * 撤销操作也要经过完整身份验证，但不受已用尽的普通业务额度阻挡。
     */
    private Identity verify(String authorization, long agentId) {
        if (authorization == null || !authorization.startsWith("Bearer ")) throw invalid();
        String secret = authorization.substring(7);
        if (!secret.startsWith("aic4ju_") || secret.length() != 50) throw invalid();
        UserToken token = tokens.selectForAuthentication(hash(secret));
        if (token == null || Boolean.TRUE.equals(token.revoked) || !Objects.equals(token.agentId, agentId)
                || token.expiresAt == null || !token.expiresAt.isAfter(LocalDateTime.now(ZoneOffset.UTC))) throw invalid();
        AccessKey key = keyMapper.selectForAuthentication(token.accessKeyHash);
        if (key == null || !Objects.equals(key.id, token.accessKeyId) || !Objects.equals(key.agentId, token.agentId)
                || !Objects.equals(key.tenantId, token.tenantId)) throw invalid();
        if (token.tenantId == null || token.tenantId <= 0) throw invalid();
        Tenant tenant = tenants.selectById(token.tenantId);
        if (tenant == null || !Boolean.TRUE.equals(tenant.enabled)) throw invalid();
        TenantContext.set(token.tenantId);
        if (agents.selectById(agentId) == null) throw invalid();
        AccessKeyScope scope = scopes.selectById(key.id);
        long currentScope = scope == null ? key.id : scope.scopeId;
        if (!Objects.equals(token.scopeId, currentScope)) throw invalid();
        ExternalSubject subject = subjectMapper.selectById(token.subjectId);
        if (subject == null || !Objects.equals(subject.accessKeyId, currentScope)) throw invalid();
        return new Identity(agentId, currentScope, token.subjectId, subject.externalId, token.id, key.id);
    }

    /**
     * 立即撤销当前用户令牌，不影响同一用户的其他令牌。
     * @param authorization 调用方身份凭证。
     * @param agentId 智能体标识。
     */
    @Transactional
    public void revoke(String authorization, long agentId) {
        Identity identity = verify(authorization, agentId);
        UserToken token = tokens.selectById(identity.tokenId());
        if (token == null) throw invalid();
        token.revoked = true;
        tokens.updateById(token);
    }

    /**
     * 处理无效相关数据，并返回处理结果。
     * @return 返回本次处理得到的无效对象或结果。
     */
    private SecurityException invalid() { return new SecurityException("用户令牌无效、已过期或无权访问此智能体"); }

    /**
     * 判断用户令牌服务Impl操作是否满足当前处理条件。
     * @param value 映射值。
     * @return 返回处理后的用户令牌服务Impl操作文本或标识。
     */
    private String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) { throw new IllegalStateException("无法验证用户令牌", error); }
    }
}
