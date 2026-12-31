package com.aic4j.service.impl.access;

import com.aic4j.service.impl.memory.MemoryEntityId;

import com.aic4j.entity.UserToken;
import com.aic4j.mapper.UserTokenMapper;
import com.aic4j.security.TenantContext;
import com.aic4j.service.AccessKeyService;
import com.aic4j.service.ExternalSubjectService;
import com.aic4j.service.UserTokenService;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 短期令牌绑定第三方凭据、智能体和实体；不会信任客户端请求中的身份。 */
@Service
public class UserTokenServiceImpl implements UserTokenService {
    private final UserTokenMapper tokens;
    private final AccessKeyService keys;
    private final ExternalSubjectService subjects;
    private final AccessRateLimiter rateLimiter;
    private final SecureRandom random = new SecureRandom();

    /**
     * @param tokens 令牌签发、撤销及联合鉴权
     * @param keys 校验签发令牌的接入方
     * @param subjects 绑定接入方提供的用户和内部实体
     * @param rateLimiter 按真实凭据和所属租户限制请求频率
     */
    public UserTokenServiceImpl(UserTokenMapper tokens, AccessKeyService keys,
            ExternalSubjectService subjects, AccessRateLimiter rateLimiter) {
        this.tokens = tokens;
        this.keys = keys;
        this.subjects = subjects;
        this.rateLimiter = rateLimiter;
    }

    /**
     * 为已通过认证的接入方签发短期用户令牌。数据库只保存令牌摘要和签发时的授权范围。
     *
     * @param authorization 可信服务端持有的接入凭据
     * @param agentId 绑定的智能体
     * @param userId 接入方从已验证登录态取得的用户标识
     * @param expiresInSeconds 生存时间，缺省 900 秒，允许 60 到 3600 秒
     * @return 仅本次签发返回的明文令牌和到期时间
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
        token.id = AccessKeyServiceImpl.tokenDigest(secret); token.tenantId = credential.tenantId(); token.accessKeyId = credential.keyId();
        token.accessKeyHash = credential.tokenHash(); token.agentId = agentId; token.scopeId = credential.scopeId();
        token.subjectId = subject; token.createdAt = LocalDateTime.now(ZoneOffset.UTC).withNano(0);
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
        // 联合查询未通过前不写入租户，后续 MyBatis-Plus 操作只能看到已核实的业务范围。
        String tokenId = AccessKeyServiceImpl.tokenDigest(secret);
        UserTokenMapper.Binding binding = tokens.selectForAuthentication(tokenId, agentId);
        if (binding == null) throw invalid();
        TenantContext.set(binding.tenantId());
        return new Identity(agentId, binding.scopeId(), binding.subjectId(), binding.externalId(),
                tokenId, binding.keyId());
    }

    /**
     * 立即撤销当前用户令牌，不影响同一用户的其他令牌。
     * @param authorization 调用方身份凭证。
     * @param agentId 智能体标识。
     */
    @Transactional
    public void revoke(String authorization, long agentId) {
        Identity identity = verify(authorization, agentId);
        // 只写撤销位，避免整行回写覆盖其他事务对过期时间或绑定信息的变更。
        tokens.update(null, new UpdateWrapper<UserToken>().eq("id", identity.tokenId()).set("revoked", true));
    }

    /** 对外统一拒绝原因，避免通过不同的错误消息枚举租户与用户。 */
    private SecurityException invalid() {
        return new SecurityException("用户令牌无效、已过期或无权访问此智能体");
    }
}
