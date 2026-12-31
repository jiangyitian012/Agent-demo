package com.aic4j.mapper;

import com.aic4j.entity.AccessKey;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 第三方调用凭据数据访问。
 * 第三方接入凭据表，仅保存令牌哈希和展示前缀；对应实体 AccessKey、数据表 aic4j_access_key。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface AccessKeyMapper extends BaseMapper<AccessKey> {
    /**
     * 校验接入凭据时尚无可信租户，需要在一条语句内核对每个表的所属范围。
     * <p>
     * 智能体和凭据必须属于同一个启用的业务租户。旧凭据没有范围映射时沿用自身编号，
     * 如果存在映射但归属错误则拒绝认证，避免错误地回退到默认范围。
     *
     * @param tokenHash 客户端提交的接入密钥摘要
     * @param agentId 本次请求的目标智能体
     * @return 可信的凭据、租户和命名空间编号，认证未通过时返回空
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT k.id, k.tenant_id, COALESCE(s.scope_id, k.id) AS scope_id
              FROM aic4j_access_key k
              JOIN aic4j_tenant t ON t.id = k.tenant_id AND t.enabled = TRUE
              JOIN ai_agent a ON a.id = k.agent_id AND a.tenant_id = k.tenant_id
              LEFT JOIN aic4j_access_key_scope s ON s.id = k.id
             WHERE k.token_hash = #{tokenHash} AND k.enabled = TRUE
               AND k.tenant_id > 0 AND k.agent_id = #{agentId}
               AND (s.id IS NULL OR s.tenant_id = k.tenant_id)
            """)
    Binding selectForAuthentication(@Param("tokenHash") String tokenHash, @Param("agentId") long agentId);

    /** 限流按原始凭据计数，只有实体映射复用共享范围。 */
    record Binding(long id, long tenantId, long scopeId) {}
}
