package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 凭据与接入方命名空间的关联；多个智能体凭据可由管理员明确配置为同一接入方。 */
@TableName("aic4j_access_key_scope")
public class AccessKeyScope {
    /** 关联的接入凭据 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;
    /** 接入方命名空间 ID。 */
    public Long scopeId;
}
