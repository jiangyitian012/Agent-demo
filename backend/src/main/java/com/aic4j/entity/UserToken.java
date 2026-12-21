package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 保存用户访问令牌的摘要和不可变身份绑定，时间使用 UTC。 */
@TableName("aic4j_user_token")
public class UserToken {
    @TableId(type = IdType.INPUT)
    public String id;
    public Long tenantId;
    public Long accessKeyId;
    public String accessKeyHash;
    public Long agentId;
    public Long scopeId;
    public String subjectId;
    public LocalDateTime expiresAt;
    public LocalDateTime createdAt;
    public Boolean revoked;
}
