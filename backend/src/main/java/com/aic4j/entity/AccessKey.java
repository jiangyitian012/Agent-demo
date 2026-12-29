package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 第三方调用凭据只保存哈希值。 */
@TableName("aic4j_access_key")
public class AccessKey {
    /** 接入凭据主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 所属租户 ID；1=aiLanggraph 历史租户；默认 1。 */
    public Long tenantId;
    /** 接入凭据名称。 */
    public String name;
    /** 关联的智能体 ID。 */
    public Long agentId;
    /** 接入凭据的哈希摘要，数据库不保存凭据明文。 */
    public String tokenHash;
    /** 接入凭据的展示前缀，不是完整令牌。 */
    public String prefix;
    /** 启用状态：1=启用，0=停用；默认 1。 */
    public Boolean enabled;
    /** 创建时间。 */
    public LocalDateTime createdAt;
}
