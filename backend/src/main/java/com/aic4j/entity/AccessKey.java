package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 第三方调用凭据只保存哈希值。 */
@TableName("aic4j_access_key")
public class AccessKey {
    @TableId(type = IdType.AUTO)
    public Long id;

    public Long tenantId;
    public String name;
    public Long agentId;
    public String tokenHash;
    public String prefix;
    public Boolean enabled;
    public LocalDateTime createdAt;
}
