package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 保存用户访问令牌的摘要和不可变身份绑定，时间使用 UTC。 */
@TableName("aic4j_user_token")
public class UserToken {
    /** 第三方用户访问令牌的哈希摘要。 */
    @TableId(type = IdType.INPUT)
    public String id;
    /** 所属租户 ID；1=aiLanggraph 历史租户。 */
    public Long tenantId;
    /** 关联的第三方接入凭据 ID。 */
    public Long accessKeyId;
    /** 签发时的接入凭据哈希，凭据轮换后旧令牌失效。 */
    public String accessKeyHash;
    /** 关联的智能体 ID。 */
    public Long agentId;
    /** 接入方命名空间 ID。 */
    public Long scopeId;
    /** 令牌绑定的内部隔离实体 ID。 */
    public String subjectId;
    /** 过期时间。 */
    public LocalDateTime expiresAt;
    /** 创建时间。 */
    public LocalDateTime createdAt;
    /** 用户访问令牌撤销状态：1=已撤销，0=未撤销；默认 0。 */
    public Boolean revoked;
}
