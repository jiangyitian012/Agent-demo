package com.aic4j.mapper;

import com.aic4j.entity.UserToken;
import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 用户令牌数据访问；首次认证仅按随机令牌摘要确定租户。
 * 第三方用户短期访问令牌；对应实体 UserToken、数据表 aic4j_user_token。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface UserTokenMapper extends BaseMapper<UserToken> {
    /**
     * 在一个数据库快照内核实令牌与当前授权，避免分次查询看见不同版本的关联记录。
     * <p>
     * 此时尚未建立租户上下文，所有关联必须显式核对租户。只接受原始接入凭据签发的
     * 有效令牌，不能因为共享记忆就复用另一把密钥的鉴权或限流额度。
     *
     * @param id 短期令牌摘要，使用主键定位单条记录
     * @param agentId 本轮指定的智能体
     * @return 数据库中已核实的实体和租户，任一授权失效时返回空
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT u.tenant_id, u.access_key_id, u.scope_id, u.subject_id, e.external_id
              FROM aic4j_user_token u
              JOIN aic4j_tenant t ON t.id = u.tenant_id AND t.enabled = TRUE
              JOIN ai_agent a ON a.id = u.agent_id AND a.tenant_id = u.tenant_id
              JOIN aic4j_access_key k ON k.id = u.access_key_id AND k.tenant_id = u.tenant_id
                   AND k.agent_id = u.agent_id AND k.token_hash = u.access_key_hash AND k.enabled = TRUE
              JOIN aic4j_external_subject e ON e.id = u.subject_id AND e.tenant_id = u.tenant_id
                   AND e.access_key_id = u.scope_id
              LEFT JOIN aic4j_access_key_scope s ON s.id = k.id
             WHERE u.id = #{id} AND u.agent_id = #{agentId} AND u.tenant_id > 0
               AND u.revoked = FALSE AND u.expires_at > UTC_TIMESTAMP()
               AND (s.id IS NULL OR s.tenant_id = u.tenant_id)
               AND u.scope_id = COALESCE(s.scope_id, k.id)
            """)
    Binding selectForAuthentication(@Param("id") String id, @Param("agentId") long agentId);

    /** 只投影认证需要的列，避免加载智能体配置、用户画像及凭据摘要。 */
    record Binding(long tenantId, long keyId, long scopeId, String subjectId, String externalId) {}
}
