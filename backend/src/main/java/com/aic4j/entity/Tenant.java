package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 独立租户，停用不删除历史数据。 */
@TableName("aic4j_tenant")
public class Tenant {
    /** 租户主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 租户登录编码，例如 ailanggraph=默认历史租户。 */
    public String code;
    /** 租户名称。 */
    public String name;
    /** 启用状态：1=启用，0=停用；默认 1。 */
    public Boolean enabled;
    /** 创建时间。 */
    public LocalDateTime createdAt;
}
